package io.jmjlabs.brainfuck;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.jmjlabs.brainfuck.demo.DemoEngine;
import org.junit.jupiter.api.Test;

class BfCompilerAndVmTest {

    private static final String HELLO_WORLD =
            "++++++++[>++++[>++>+++>+++>+<<<<-]>+>+>->>+[<]<-]>>.>---.+++++++..+++.>>.<-.<.+++.------.--------.>>+.>++.";

    @Test
    void executesHelloWorldWithSubstantialStepReductionUnderOptimizer() {
        BfCompiler.CompiledProgram unopt = BfCompiler.compile(HELLO_WORLD, false);
        BfCompiler.CompiledProgram opt = BfCompiler.compile(HELLO_WORLD, true);

        BfVm vm = new BfVm(30_000, 1_000_000L);
        BfVm.RunResult r0 = vm.execute(unopt, "");
        BfVm.RunResult r1 = vm.execute(opt, "");

        assertEquals("Hello World!\n", r0.stdout());
        assertEquals("Hello World!\n", r1.stdout());
        assertTrue(r1.irOpCount() < r0.irOpCount(), "Optimized IR should have fewer instructions");
        assertTrue(r1.stepsExecuted() < r0.stepsExecuted() / 2, "Optimized execution should cut VM steps by > 2x");
    }

    @Test
    void handlesStdinEchoUnsignedByteWrapClearAndMulAddIdioms() {
        // Cat loop echoing stdin until EOF (0)
        BfCompiler.CompiledProgram cat = BfCompiler.compile(",[.,]", true);
        BfVm vm = new BfVm(128, 10_000L);
        assertEquals("jmjlabs", vm.execute(cat, "jmjlabs").stdout());

        // 0 - 1 wraps to 255; [->+++<] multiplies cell0=10 into cell1=30; [-] clears cell1
        String math = "++++++++++[->+++<]>";
        BfVm.RunResult mr = vm.execute(BfCompiler.compile(math, true), "");
        assertEquals(30, mr.tapeWindow()[1]);

        BfVm.RunResult wrap = vm.execute(BfCompiler.compile("-", true), "");
        assertEquals(255, wrap.tapeWindow()[0]);
    }

    @Test
    void detectsUnmatchedBracketsOutOfBoundsPointerAndInfiniteLoops() {
        assertThrows(BfException.class, () -> BfCompiler.compile("++[>+.", true));
        assertThrows(BfException.class, () -> BfCompiler.compile("++]+", true));

        BfVm vm = new BfVm(16, 500L);
        assertThrows(BfException.class, () -> vm.execute(BfCompiler.compile("<", true), ""));
        assertThrows(BfException.class, () -> vm.execute(BfCompiler.compile("+[]", false), ""));
    }

    @Test
    void emitsValidCSourceAndRunsDemoEngine() {
        BfCompiler.CompiledProgram prog = BfCompiler.compile("+++[-][->++<]>.", true);
        String cCode = BfCompiler.transpileToC(prog.instructions(), 30000);
        assertTrue(cCode.contains("tape[dp] = 0;"));
        assertTrue(cCode.contains("putchar(tape[dp]);"));

        DemoEngine eng = new DemoEngine();
        String json = eng.dispatchJson("{\"optimize\":\"true\",\"view\":\"run\"}");
        assertTrue(json.contains("\"ok\":true"));
        assertTrue(DemoEngine.runCliDemo().contains("Hello World!"));
    }
}
