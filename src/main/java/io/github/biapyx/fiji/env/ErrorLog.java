package io.github.biapyx.fiji.env;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import ij.IJ;
import ij.WindowManager;

/**
 * The details of a BiaPy error (the last lines of its output and the traceback) in Fiji's Log window, shown in front:
 * the error popups only have the last line, which is not enough to report or fix most problems.
 */
public final class ErrorLog {

	private static final int LINES = 200;

	private ErrorLog() {
	}

	/** Keeps the last lines of an output. */
	public static final class Tail implements Consumer<String> {
		private final ArrayDeque<String> lines = new ArrayDeque<>();

		@Override
		public synchronized void accept(String line) {
			if (lines.size() == LINES) lines.poll();
			lines.add(line);
		}

		synchronized List<String> lines() {
			return new ArrayList<>(lines);
		}

		synchronized boolean contains(String text) {
			for (String l : lines)
				if (l.contains(text)) return true;
			return false;
		}
	}

	/**
	 * Writes "[BiaPy] {@code what} failed", the plugin version and the system, the last lines of {@code output} (may be
	 * null) and {@code details}, and brings the Log window to the front.
	 */
	public static void report(String what, Tail output, String details) {
		StringBuilder sb = new StringBuilder();
		sb.append("[BiaPy] ").append(what).append(" failed (plugin ").append(io.github.biapyx.fiji.BiaPyFiji.PLUGIN_VERSION)
				.append(", ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version"))
				.append(' ').append(System.getProperty("os.arch")).append(")\n");
		List<String> lines = output == null ? new ArrayList<>() : output.lines();
		if (!lines.isEmpty()) {
			sb.append("--- last lines of its output ---\n");
			for (String l : lines)
				sb.append(l).append('\n');
		}
		if (details != null && !details.isEmpty()) sb.append("--- error ---\n").append(details).append('\n');
		IJ.log(sb.toString());
		java.awt.Window log = WindowManager.getWindow("Log");
		if (log != null) java.awt.EventQueue.invokeLater(log::toFront);
	}
}
