package io.jmjlabs.brainfuck.cli;

import io.jmjlabs.brainfuck.BfCompiler;
import io.jmjlabs.brainfuck.BfException;
import io.jmjlabs.brainfuck.BfVm;
import io.jmjlabs.brainfuck.demo.DemoEngine;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        boolean optimize = true;
        boolean emitIr = false;
        boolean emitC = false;
        int tapeCells = BfVm.DEFAULT_TAPE_CELLS;
        long maxSteps = 20_000_000L;
        String inlineCode = null;
        String stdinText = "";
        String filePath = null;

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--demo", "-demo" -> {
                    System.out.print(DemoEngine.runCliDemo());
                    return;
                }
                case "--no-opt", "-O0" -> optimize = false;
                case "--dump-ir" -> emitIr = true;
                case "--emit-c" -> emitC = true;
                case "-e", "--eval" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("ast-brainfuck: missing source for -e");
                        System.exit(2);
                    }
                    inlineCode = args[++i];
                }
                case "--input" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("ast-brainfuck: missing string for --input");
                        System.exit(2);
                    }
                    stdinText = args[++i];
                }
                case "--cells" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("ast-brainfuck: missing integer for --cells");
                        System.exit(2);
                    }
                    tapeCells = Integer.parseInt(args[++i]);
                }
                case "--max-steps" -> {
                    if (i + 1 >= args.length) {
                        System.err.println("ast-brainfuck: missing integer for --max-steps");
                        System.exit(2);
                    }
                    maxSteps = Long.parseLong(args[++i]);
                }
                default -> {
                    if (a.startsWith("-")) {
                        System.err.println("ast-brainfuck: unknown option " + a);
                        System.exit(2);
                    }
                    filePath = a;
                }
            }
        }

        try {
            String source;
            if (inlineCode != null) {
                source = inlineCode;
            } else if (filePath != null) {
                source = Files.readString(Path.of(filePath), StandardCharsets.UTF_8);
            } else {
                System.err.println("usage: ast-brainfuck [--emit-c | --dump-ir] [-O0] [-e code | file.bf]");
                System.exit(2);
                return;
            }

            BfCompiler.CompiledProgram prog = BfCompiler.compile(source, optimize);
            if (emitC) {
                System.out.print(BfCompiler.transpileToC(prog.instructions(), tapeCells));
                return;
            }
            if (emitIr) {
                System.out.println(BfCompiler.formatDisassembly(prog.instructions()));
                return;
            }

            BfVm vm = new BfVm(tapeCells, maxSteps);
            BfVm.RunResult res = vm.execute(prog, stdinText);
            System.out.print(res.stdout());
        } catch (BfException ex) {
            System.err.println("ast-brainfuck: " + ex.getMessage());
            System.exit(1);
        } catch (IOException ex) {
            System.err.println("ast-brainfuck: I/O error: " + ex.getMessage());
            System.exit(2);
        }
    }
}
