package io.github.biapyx.fiji;

import io.github.biapyx.fiji.wizard.WizardModel;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
/**
 * Checks of the wizard state for 2D models on 3D data (TEST.MODEL_2D_ON_3D; no Python needed): the answers of the
 * Dimensions question, when the planes, tracking and test voxel size questions are asked, the answers sent, and the
 * 2D zoo models listed for 3D images (selecting one switches the Dimensions answer).
 */
public class WizardModel2dOn3dCheck {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("ok: " + what); }
	public static void main(String[] a) {
		WizardModel m = new WizardModel();
		int dims = m.questionFor("PROBLEM.NDIM"), wf = m.questionFor("PROBLEM.TYPE"), tr = m.questionFor("PROBLEM.TRACKING.ENABLE");
		int planes = m.questionFor("TEST.MODEL_2D_ON_3D.PLANES"), phases = m.questionFor("TRAIN.ENABLE");
		int test = m.questionFor("DATA.TEST.PATH"), tvox = m.questionFor("voxel_size DATA.TEST.PATH");
		int sel = m.questionFor("MODEL.BMZ.SOURCE_MODEL_ID");
		check(planes == sel + 1 && m.getQuestion(planes).section == 2, "planes question after the model selection, in Model");
		m.setChoice(dims, 3);
		check("volumes".equals(m.testInput()) && m.getAnswer("PROBLEM.NDIM").getAsString().equals("2D"), "volumes: 2D model, testInput");
		check(!m.isVisible(planes), "planes hidden before the workflow");
		m.setChoice(wf, 1);
		check(m.isVisible(planes) && !m.isVisible(tr), "instance seg: planes shown, tracking hidden");
		m.setChoice(wf, 3);
		check(!m.isVisible(planes), "super-resolution: planes hidden");
		m.setChoice(wf, 1);
		m.setChoice(planes, 1);
		m.setChoice(phases, 1);
		m.setPath(test, "/vol");
		JsonObject dc = new JsonObject(); dc.addProperty("DATA.PATCH_SIZE_C", 1);
		JsonObject si = new JsonObject(), fp = new JsonObject(); fp.addProperty("n_calibrated", 0); si.add("fingerprint", fp);
		m.setDataChecked(test, dc, si);
		check(m.isVisible(tvox), "uncalibrated test volumes: test voxel size asked (before the planes)");
		m.setChoice(planes, 0);
		JsonObject j = m.toJson();
		check(j.get("TEST.MODEL_2D_ON_3D.PLANES").equals(JsonParser.parseString("[\"xy\"]"))
				&& j.get("TEST.MODEL_2D_ON_3D.ENABLE").getAsBoolean(), "answers sent: " + j.get("TEST.MODEL_2D_ON_3D.PLANES") + " " + j.get("TEST.MODEL_2D_ON_3D.INPUT"));
		m.setChoice(dims, 2);
		check("stacked_2d_images".equals(m.testInput()) && !m.isVisible(planes) && !m.isVisible(tr), "stacked: no planes, no tracking");
		check(!m.isDataChecked(m.getQuestion(test)), "changing the dimensions answer un-checks the test folder");
		m.setChoice(dims, 3);
		check(m.isVisible(planes) && !m.isVisible(tvox), "volumes again: planes asked, test voxel size once the folder is checked again");
		m.setChoice(dims, 0);
		check(!m.isVisible(planes) && !m.isVisible(tvox), "2D: no planes nor test voxel size");
		check(m.testInput() == null && m.isVisible(tr) && !m.toJson().get("TEST.MODEL_2D_ON_3D.ENABLE").getAsBoolean(), "2D: tracking asked, disabled");

		// 2D zoo models for 3D images
		m.clear();
		m.setChoice(dims, 1);
		m.setChoice(wf, 1);
		m.setChoice(tr, 0);
		m.setChoice(phases, 0);
		check(!m.with2dModels(), "a job that trains: only 3D models");
		m.setChoice(phases, 1);
		check(m.with2dModels() && "3D".equals(m.searchNdim()), "3D images, test only: 2D models listed too");
		m.setPath(test, "/vol");
		m.setDataChecked(test, dc, si);
		m.selectExternalModel(sel, "cellpose2d", "BioImage Model Zoo", new JsonObject(), true);
		check(m.getAnswered(dims).equals(3) && "volumes".equals(m.testInput()) && m.isVisible(planes)
				&& m.isDataChecked(m.getQuestion(test)) && m.isSet("MODEL.BMZ.SOURCE_MODEL_ID"),
				"2D model selected: dimensions '3D images, processed with a 2D model', planes asked, test folder still checked");
		check(m.with2dModels() && "3D".equals(m.searchNdim()), "the models found still apply");
		m.selectExternalModel(sel, "cellpose3d", "BioImage Model Zoo", new JsonObject(), false);
		check(m.getAnswered(dims).equals(1) && m.testInput() == null && !m.isVisible(planes)
				&& m.isDataChecked(m.getQuestion(test)), "3D model selected: dimensions back to '3D images'");
		m.selectExternalModel(sel, "cellpose2d", "BioImage Model Zoo", new JsonObject(), true);
		m.setPath(test, "/other");
		check(m.getAnswered(dims).equals(1) && !m.isSet("MODEL.BMZ.SOURCE_MODEL_ID"), "zoo model reset: dimensions back to '3D images'");
		m.setDataChecked(test, dc, si);
		m.selectExternalModel(sel, "cellpose2d", "BioImage Model Zoo", new JsonObject(), true);
		m.setChoice(dims, 3);
		check("2D".equals(m.searchNdim()) && !m.with2dModels(), "answered by the user: 2D models only");
		m.setChoice(dims, 1);
		m.setChoice(wf, 1);
		m.selectExternalModel(sel, "cellpose3d", "BioImage Model Zoo", new JsonObject(), false);
		check(m.getAnswered(dims).equals(1), "a 3D model on 3D images: nothing switched");
	}
}
