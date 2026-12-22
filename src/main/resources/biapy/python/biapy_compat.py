"""
Fixes for bugs of released BiaPy versions, so the plugin works with them until a release includes the fix. The
bridge calls these functions instead of BiaPy's own.

Each fix is fixed in BiaPy itself and names the first release that includes it (None: not fixed in BiaPy yet). It is
only applied to older versions. Once the oldest BiaPy the plugin supports includes a fix, delete it from here.
"""
from packaging.version import Version

# First BiaPy release after 3.7.4, for the fixes made in BiaPy after it
NEXT_RELEASE = "3.7.5"

# Zoo models whose packaged ResUNet_SE builds Squeeze-and-Excitation blocks that its forward never uses, so their
# parameters get no gradient and DDP training fails unless it looks for unused parameters (not fixed in BiaPy)
BMZ_MODELS_WITH_UNUSED_PARAMETERS = {"committed-octopus", "demanding-dromedary", "gorgeous-whale", "venomous-swan"}


def needed(fixed_in):
    """Whether the BiaPy installed is older than the release that includes a fix (None: no release does)."""
    import biapy

    return fixed_in is None or Version(biapy.__version__) < Version(fixed_in)


def build_config(answers, gpus=None):
    """biapy.wizard.config_builder.build_config (same arguments and result), with the fixes it needs."""
    from biapy.wizard import config_builder

    cfg, report = config_builder.build_config(answers, gpus)
    model = cfg.get("MODEL", {})
    if needed(None) and model.get("SOURCE") == "bmz" and model.get("BMZ", {}).get("SOURCE_MODEL_ID") in BMZ_MODELS_WITH_UNUSED_PARAMETERS:
        model["FIND_UNUSED_PARAMETERS"] = True
    return cfg, report
