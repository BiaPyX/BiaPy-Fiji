package io.github.biapyx.fiji.gui;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

/**
 * Checks of the files dropped on path fields ({@link UiUtils#acceptFileDrops}), no Python needed. A real drag from
 * the system's file browser can't run headless: the transfers here are the ones the systems send (a file list on
 * macOS and Windows, a text/uri-list on some Linux file managers), given to the field's handler as Swing does.
 */
public class FileDropCheck {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("ok: " + what); }

	/** A file list, as macOS, Windows and most Linux file managers drop files. */
	static Transferable files(File... files) {
		return transfer(DataFlavor.javaFileListFlavor, new ArrayList<>(Arrays.asList(files)));
	}

	/** A text/uri-list, as some Linux file managers drop files. */
	static Transferable uriList(String text) throws Exception {
		return transfer(new DataFlavor("text/uri-list;class=java.lang.String"), text);
	}

	private static Transferable transfer(DataFlavor flavor, Object data) {
		return new Transferable() {
			@Override public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[] { flavor }; }
			@Override public boolean isDataFlavorSupported(DataFlavor f) { return flavor.equals(f); }
			@Override public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
				if (!isDataFlavorSupported(f)) throw new UnsupportedFlavorException(f);
				return data;
			}
		};
	}

	/** Gives the transfer to the field's handler as Swing does (a paste: there is no drop location headless). */
	static boolean drop(JTextField field, Transferable t) {
		TransferHandler.TransferSupport s = new TransferHandler.TransferSupport(field, t);
		TransferHandler h = field.getTransferHandler();
		return h.canImport(s) && h.importData(s);
	}

	public static void main(String[] a) throws Exception {
		File dir = Files.createTempDirectory("biapy drop").toFile(); // a space, escaped as %20 in URIs
		File pth = new File(dir, "my model-best.pth");
		Files.write(pth.toPath(), new byte[0]);
		dir.deleteOnExit();
		pth.deleteOnExit();
		List<File> got = new ArrayList<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				run(dir, pth, got);
			} catch (Exception e) {
				throw new RuntimeException(e);
			}
		});
		System.out.println("All checks passed");
	}

	private static void run(File dir, File pth, List<File> got) throws Exception {
		JTextField field = new JTextField("old text");
		UiUtils.acceptFileDrops(field, false, got::add);

		check(drop(field, files(pth)) && field.getText().equals(pth.getAbsolutePath()) && got.equals(Arrays.asList(pth)),
				"a file list: the field shows the file and the drop is handled as Browse");
		check(ij.Prefs.get("biapy.last_dir", "").equals(dir.getAbsolutePath()), "Browse opens next in the folder dropped from");

		got.clear();
		File other = new File(dir, "other.pth");
		check(drop(field, files(other, pth)) && field.getText().equals(other.getAbsolutePath()) && got.size() == 1,
				"several files: the first one");

		got.clear();
		check(drop(field, uriList("# comment\r\n" + pth.toURI().toASCIIString() + "\r\n"))
				&& field.getText().equals(pth.getAbsolutePath()) && got.size() == 1,
				"a text/uri-list (Linux), with a space escaped: " + pth.toURI().toASCIIString());
		for (String host : new String[] { "", "localhost" }) {
			String uri = "file://" + host + pth.toURI().getRawPath();
			field.setText("");
			check(drop(field, uriList(uri + "\r\n")) && field.getText().equals(pth.getAbsolutePath()), "as Linux sends it: " + uri);
		}

		got.clear();
		field.setText("");
		check(!drop(field, uriList("https://example.org/model.pth")) && field.getText().isEmpty() && got.isEmpty(),
				"a web address is not a file: refused");

		field.setText("abc");
		field.setCaretPosition(3);
		check(drop(field, new StringSelection("/typed/path")) && field.getText().equals("abc/typed/path") && got.isEmpty(),
				"text still goes in as text, without the callback");

		field.selectAll();
		Clipboard clip = new Clipboard("check");
		field.getTransferHandler().exportToClipboard(field, clip, TransferHandler.COPY);
		check("abc/typed/path".equals(clip.getData(DataFlavor.stringFlavor)), "copy still works");
		field.select(0, 3);
		field.getTransferHandler().exportToClipboard(field, clip, TransferHandler.MOVE);
		check(field.getText().equals("/typed/path") && "abc".equals(clip.getData(DataFlavor.stringFlavor)), "cut still works");
		check(field.getTransferHandler().getSourceActions(field) == TransferHandler.COPY_OR_MOVE, "text can be dragged out");

		field.setText("busy");
		field.setEnabled(false);
		check(!drop(field, files(pth)) && field.getText().equals("busy") && got.isEmpty(), "disabled field: refused");

		JTextField folder = new JTextField();
		List<File> folders = new ArrayList<>();
		UiUtils.acceptFileDrops(folder, true, folders::add);
		check(drop(folder, files(pth)) && folder.getText().equals(dir.getAbsolutePath()) && folders.equals(Arrays.asList(dir)),
				"folder field, a file dropped: its folder");
		check(drop(folder, files(dir)) && folder.getText().equals(dir.getAbsolutePath()), "folder field, a folder dropped");

		JTextField noCallback = new JTextField();
		UiUtils.acceptFileDrops(noCallback, true, null);
		check(drop(noCallback, files(dir)) && noCallback.getText().equals(dir.getAbsolutePath()), "no callback needed");
	}
}
