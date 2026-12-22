"""
Tests of the Python bridge (biapy_fiji_bridge.py). The wizard's logic is BiaPy's (biapy.wizard) and is tested
in BiaPy (tests/test_wizard.py); here only what the plugin adds: the files shipped and the "serve" mode.
Needs a BiaPy with biapy.wizard in the Python running the tests:
    python -m pytest src/test/python/test_bridge.py
"""
import glob
import io
import json
import os
import re
import subprocess
import sys
from types import SimpleNamespace

import numpy as np
import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
PYTHON_DIR = os.path.join(HERE, "..", "..", "main", "resources", "biapy", "python")
BRIDGE = os.path.join(PYTHON_DIR, "biapy_fiji_bridge.py")
RESULT_PREFIX = "BIAPY_FIJI_RESULT:"


def test_python_files_shipped():
    # The Java side extracts an explicit list of files from the jar (PythonBridge.FILES)
    java = os.path.join(HERE, "..", "..", "main", "java", "io", "github", "biapyx", "fiji", "env", "PythonBridge.java")
    block = re.search(r"FILES = \{([^}]*)\}", open(java).read()).group(1)
    listed = set(re.findall(r'"([^"]+)"', block))
    present = {os.path.relpath(f, PYTHON_DIR) for f in glob.glob(os.path.join(PYTHON_DIR, "**", "*.py"), recursive=True)}
    assert present == listed


def test_serve(tmp_path):
    pytest.importorskip("biapy.wizard")
    import tifffile

    folder = tmp_path / "x"
    folder.mkdir()
    for i in range(3):
        tifffile.imwrite(str(folder / "{}.tif".format(i)), np.zeros((32, 32), np.uint8))
    one = tmp_path / "one"
    one.mkdir()
    tifffile.imwrite(str(one / "stack.tif"), np.zeros((32, 32), np.uint8))
    requests = [
        {"command": "check_data", "args": {"folder": str(folder), "key": "DATA.TRAIN.PATH", "workflow": "SEMANTIC_SEG", "ndim": "2D"}},
        {"command": "check_data", "args": {"folder": str(tmp_path / "nope"), "key": "DATA.TRAIN.PATH", "workflow": "SEMANTIC_SEG", "ndim": "2D"}},
        {"command": "unknown", "args": {}},
        # A time-lapse to track: its frames (one file per frame), and a folder with a single file
        {"command": "check_data", "args": {"folder": str(folder), "key": "DATA.TEST.PATH", "workflow": "INSTANCE_SEG", "ndim": "2D", "tracking": True}},
        {"command": "check_data", "args": {"folder": str(one), "key": "DATA.TEST.PATH", "workflow": "INSTANCE_SEG", "ndim": "2D", "tracking": True}},
    ]
    out = subprocess.run(
        [sys.executable, BRIDGE, "serve"],
        input="".join(json.dumps(r) + "\n" for r in requests),
        capture_output=True, text=True, timeout=300,
    ).stdout
    results = [json.loads(line[len(RESULT_PREFIX):]) for line in out.splitlines() if line.startswith(RESULT_PREFIX)]
    assert len(results) == 5  # one per request, the process survives errors
    assert results[0]["ok"] and not results[0]["result"]["error"]
    assert results[0]["result"]["data_constraints"]["DATA.TRAIN.PATH"] == 3
    assert results[1]["ok"] and results[1]["result"]["error"]
    assert not results[2]["ok"]
    assert not results[3]["result"]["error"]
    assert "one image per frame" in results[4]["result"]["error_message"]


def test_compat_fixes(monkeypatch):
    """biapy_compat's fixes not made in BiaPy yet: zoo models with unused parameters train looking for them."""
    pytest.importorskip("biapy.wizard")
    from biapy.wizard import config_builder

    sys.path.insert(0, PYTHON_DIR)
    import biapy_compat

    def fake_build_config(answers, gpus=None):
        return {"MODEL": {"SOURCE": "bmz", "BMZ": {"SOURCE_MODEL_ID": answers["model"]}}}, {"lines": []}

    monkeypatch.setattr(config_builder, "build_config", fake_build_config)
    assert biapy_compat.build_config({"model": "gorgeous-whale"})[0]["MODEL"]["FIND_UNUSED_PARAMETERS"]
    assert "FIND_UNUSED_PARAMETERS" not in biapy_compat.build_config({"model": "other"})[0]["MODEL"]


def test_apply_model_device_and_channels(monkeypatch):
    """A process that built a model on a device asks to be restarted for another; the raw channels are counted."""
    pytest.importorskip("biapy.wizard")
    from biapy.config.config import Config

    sys.path.insert(0, PYTHON_DIR)
    import biapy_fiji_bridge as bridge

    monkeypatch.setitem(bridge._applied, "device", "2")
    assert bridge.cmd_load_model({"model": "m.pth", "out_dir": "/tmp", "gpu": ""}) == {"restart": True}
    with pytest.raises(RuntimeError):
        bridge._model({"model": "m.pth", "out_dir": "/tmp", "gpu": "3"})

    cfg = Config("/tmp", "x").get_cfg_defaults()
    cfg.PROBLEM.NDIM = "2D"
    cfg.PROBLEM.INSTANCE_SEG.DATA_CHANNELS = ["F", "C", "M"]
    assert [(o["channel"], o["count"]) for o in bridge._instance_outputs(cfg)] == [("F", 1), ("C", 1), ("M", 1)]
    cfg.PROBLEM.INSTANCE_SEG.DATA_CHANNELS = ["F", "R"]
    cfg.PROBLEM.INSTANCE_SEG.DATA_CHANNELS_EXTRA_OPTS = [{"R": {"nrays": 16}}]
    cfg.DATA.N_CLASSES = 3
    assert [(o["channel"], o["count"]) for o in bridge._instance_outputs(cfg)] == [("F", 1), ("R", 16), ("class", 3)]
    # A zoo model described from its search entry, without downloading it
    zoo = {"workflow_type": "INSTANCE_SEG", "ndim": "3D", "imposed_vars": {
        "PROBLEM.INSTANCE_SEG.DATA_CHANNELS": ["F", "C", "M"], "DATA.PATCH_SIZE": [80, 80, 80, 3]}}
    d = bridge.cmd_describe_model({"model": "x", "zoo": zoo})
    assert (d["channels"], d["ndim"], d["post_processing"]) == (3, "3D", False)
    assert [o["channel"] for o in d["instance_outputs"]] == ["F", "C", "M"]


def test_apply_model_outputs(monkeypatch, tmp_path):
    """The outputs of predict() as the Java side reads them."""
    pytest.importorskip("biapy.wizard")
    import pandas as pd

    sys.path.insert(0, PYTHON_DIR)
    import biapy_fiji_bridge as bridge

    image = str(tmp_path / "image.npy")
    np.save(image, np.zeros((4, 5, 1), np.uint8))
    points = pd.DataFrame({"pred_id": [1], "axis-0": [2.0], "axis-1": [3.0], "probability": [float("nan")]})
    labels = np.arange(20, dtype=np.int64).reshape(4, 5)
    asked = {}

    def predict(img, output=None, progress=None, **kw):  # a BiaPy whose predict() returns the outputs
        asked["output"] = output
        progress(1, 2)
        progress(2, 2)
        return {"raw": np.ones((4, 5, 2), np.float32).T.copy().T, "final": labels, "post": 3, "points": points}

    cfg = SimpleNamespace(PROBLEM=SimpleNamespace(NDIM="2D", TYPE="INSTANCE_SEG"))
    monkeypatch.setattr(bridge, "_model", lambda args: SimpleNamespace(cfg=cfg, predict=predict))
    out = io.StringIO()
    monkeypatch.setattr(bridge, "_STDOUT", out)
    res = json.loads(json.dumps(bridge.cmd_apply_model({"image": image, "outputs": ["raw", "final"]})))
    assert asked["output"] == ["raw", "final"]
    assert [json.loads(line[len(bridge.PROGRESS_PREFIX):])["done"] for line in out.getvalue().splitlines()] == [1, 2]
    raw, final = np.load(res["raw"]["npy"]), np.load(res["final"]["npy"])
    assert raw.shape == (1, 4, 5, 2) and raw.flags.c_contiguous  # (z, y, x, c), C order as Java reads it
    assert final.shape == (1, 4, 5, 1) and (final[0, ..., 0] == labels).all()
    assert res["post"] == {"value": 3}
    assert res["points"]["columns"] == ["pred_id", "axis-0", "axis-1", "probability"]
    assert res["points"]["rows"] == [[1, 2.0, 3.0, None]]

    # A 2D model on a stack ("planes"): predict() gets them, and its outputs are 3D
    def predict_volume(img, output=None, progress=None, **kw):
        asked.update(kw)
        return {"final": np.zeros((3, 4, 5), np.uint16)}

    monkeypatch.setattr(bridge, "_model", lambda args: SimpleNamespace(cfg=cfg, predict=predict_volume))
    res = bridge.cmd_apply_model({"image": image, "outputs": ["final"], "planes": ["xy", "xz", "yz"], "anisotropy": 2.0})
    assert asked["planes"] == ["xy", "xz", "yz"] and asked["anisotropy"] == 2.0
    assert np.load(res["final"]["npy"]).shape == (3, 4, 5, 1)
