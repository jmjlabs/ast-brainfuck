package io.jmjlabs.brainfuck.demo;

import io.jmjlabs.brainfuck.BfCompiler;
import io.jmjlabs.brainfuck.BfException;
import io.jmjlabs.brainfuck.BfVm;

public final class DemoEngine {

    public String dispatchJson(String requestJson) {
        String source = extractJsonString(requestJson, "source", "++++++++[>++++[>++>+++>+++>+<<<<-]>+>+>->>+[<]<-]>>.>---.+++++++..+++.>>.<-.<.+++.------.--------.>>+.>++.");
        String stdin = extractJsonString(requestJson, "stdin", "");
        boolean optimize = !"false".equalsIgnoreCase(extractJsonString(requestJson, "optimize", "true"));
        String view = extractJsonString(requestJson, "view", "run");

        try {
            BfCompiler.CompiledProgram compiled = BfCompiler.compile(source, optimize);
            BfVm vm = new BfVm(BfVm.DEFAULT_TAPE_CELLS, 2_000_000L);
            BfVm.RunResult res = vm.execute(compiled, stdin);

            StringBuilder tapeDump = new StringBuilder();
            int[] win = res.tapeWindow();
            for (int i = 0; i < win.length; i++) {
                if (i > 0) {
                    tapeDump.append(' ');
                }
                tapeDump.append('[').append(i).append("]=").append(win[i]);
                if (i == res.finalDp()) {
                    tapeDump.append('*');
                }
            }

            String cSource = BfCompiler.transpileToC(compiled.instructions(), 30000);
            String dis = BfCompiler.formatDisassembly(compiled.instructions());

            String panelText;
            if ("ir".equalsIgnoreCase(view)) {
                panelText = "--- Optimizing IR Disassembly (" + res.irOpCount() + " ops from " + res.rawOpCount() + " raw commands) ---\n" + dis;
            } else if ("c".equalsIgnoreCase(view)) {
                panelText = cSource;
            } else {
                panelText = "--- Program Stdout ---\n" + res.stdout()
                        + "\n\n--- Tape Memory Window (Cells 0..15, * = Final DP) ---\n" + tapeDump
                        + "\n\n--- First 24 IR Instructions ---\n" + truncateLines(dis, 24);
            }

            StringBuilder resp = new StringBuilder();
            resp.append("{\"ok\":true");
            resp.append(",\"raw_ops\":").append(res.rawOpCount());
            resp.append(",\"ir_ops\":").append(res.irOpCount());
            resp.append(",\"steps\":").append(res.stepsExecuted());
            resp.append(",\"final_dp\":").append(res.finalDp());
            resp.append(",\"panel_output\":");
            appendJsonString(panelText, resp);
            resp.append("}");
            return resp.toString();
        } catch (BfException ex) {
            StringBuilder resp = new StringBuilder();
            resp.append("{\"ok\":false,\"error\":");
            appendJsonString(ex.getMessage(), resp);
            resp.append("}");
            return resp.toString();
        }
    }

    public static String runCliDemo() {
        String helloBf = "++++++++[>++++[>++>+++>+++>+<<<<-]>+>+>->>+[<]<-]>>.>---.+++++++..+++.>>.<-.<.+++.------.--------.>>+.>++.";
        BfCompiler.CompiledProgram unopt = BfCompiler.compile(helloBf, false);
        BfCompiler.CompiledProgram opt = BfCompiler.compile(helloBf, true);

        BfVm vm = new BfVm(BfVm.DEFAULT_TAPE_CELLS, 2_000_000L);
        BfVm.RunResult rUnopt = vm.execute(unopt, "");
        BfVm.RunResult rOpt = vm.execute(opt, "");

        StringBuilder out = new StringBuilder();
        out.append("=== ast-brainfuck Optimizing IR Compiler (RLE + Loop Idioms) & Tape VM Demonstration ===\n\n");
        out.append("Stdout Output      : ").append(rOpt.stdout());
        out.append("Raw BF Commands    : ").append(rOpt.rawOpCount()).append("\n");
        out.append("Optimized IR Ops   : ").append(rOpt.irOpCount()).append("\n");
        out.append("Unoptimized Steps  : ").append(rUnopt.stepsExecuted()).append("\n");
        out.append("Optimized VM Steps : ").append(rOpt.stepsExecuted()).append("\n\n");
        out.append("--- Optimized IR Disassembly ---\n").append(BfCompiler.formatDisassembly(opt.instructions())).append("\n");
        return out.toString();
    }

    private static String truncateLines(String s, int maxLines) {
        String[] lines = s.split("\n");
        if (lines.length <= maxLines) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < maxLines; i++) {
            sb.append(lines[i]).append('\n');
        }
        sb.append("... (").append(lines.length - maxLines).append(" more instructions)");
        return sb.toString();
    }

    private static String extractJsonString(String json, String key, String fallback) {
        if (json == null) {
            return fallback;
        }
        String needle = "\"" + key + "\"";
        int kPos = json.indexOf(needle);
        if (kPos < 0) {
            return fallback;
        }
        int colon = json.indexOf(':', kPos + needle.length());
        if (colon < 0) {
            return fallback;
        }
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) {
            i++;
        }
        if (i >= json.length() || json.charAt(i) != '"') {
            return fallback;
        }
        i++;
        StringBuilder sb = new StringBuilder();
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\' && i < json.length()) {
                char esc = json.charAt(i++);
                switch (esc) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    default -> sb.append(esc);
                }
            } else {
                sb.append(c);
            }
        }
        return fallback;
    }

    private static void appendJsonString(String s, StringBuilder sb) {
        sb.append('"');
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (c < 0x20) {
                            sb.append("\\u00");
                            sb.append(Character.forDigit((c >> 4) & 0xF, 16));
                            sb.append(Character.forDigit(c & 0xF, 16));
                        } else {
                            sb.append(c);
                        }
                    }
                }
            }
        }
        sb.append('"');
    }
}
