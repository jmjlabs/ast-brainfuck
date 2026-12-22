# ast-brainfuck

Optimizing Brainfuck intermediate-representation (`IR`) compiler, peephole loop-idiom recognizer (`CLEAR`, `SCAN`, `MUL_ADD`), ANSI C source transpiler (`--emit-c`), and 30,000-cell unsigned byte-tape virtual machine in Java 25 LTS with a TeaVM AOT browser playground.

## System Intention & Functional Specification

`ast-brainfuck` compiles raw 8-command Brainfuck programs (`+ - < > . , [ ]`) through a multi-pass optimizing pipeline rather than interpreting characters one-by-one:

- **Run-Length Contraction (`RLE`):** Folds consecutive runs of `+`/`-` into single `ADD(delta)` ops and `>`/`<` runs into single `MOVE(offset)` ops, dropping net-zero cancellations (`+-`, `><`) completely.
- **Peephole Loop-Idiom Recognition:** Lowers ubiquitous inner loops into constant-time superinstructions: `[-]` and `[+]` fold into `CLEAR` (`tape[dp] = 0`), `[>]` and `[<]` fold into `SCAN(stride)`, and balanced single-target copy/scale loops (`[->+++<]`, `[-<<+>>]`) fold into `MUL_ADD(offset, factor)`.
- **Pre-Linked O(1) Branch Targets & C Transpiler:** Validates bracket balance with exact `(line, column)` diagnostics, pre-computes `JMP_ZERO` and `JMP_NONZERO` jump offsets at compile time, and optionally transpiles the optimized IR directly to standalone ANSI C (`--emit-c`).
- **Hardened 30,000-Cell Tape VM:** Executes 8-bit unsigned wrapping cell arithmetic (`0..255`), checks data-pointer boundaries (`0 <= dp < tapeSize`), maps `EOF` on `,` to `0`, and enforces `--max-steps` infinite-loop guards.

## Architecture & Data Flow

```text
  Raw Brainfuck Source (+ - < > . , [ ])
                    |
                    v
 +----------------------------------------------------------+
 |                      ast-brainfuck                       |
 |                                                          |
 |  +----------------------+    +------------------------+  |
 |  | RLE Contraction &    |--->| Peephole Loop Folder   |  |
 |  | Bracket Line/Col Val |    | - [-] -> CLEAR         |  |
 |  +----------------------+    | - [>] -> SCAN          |  |
 |                              | - [->+k<] -> MUL_ADD   |  |
 |                              +-----------+------------+  |
 |                                          |               |
 |                            +-------------+---------+     |
 |                        [Execute]              [--emit-c] |
 |                            v                       v     |
 |                  +-------------------+    +------------+ |
 |                  | 30,000-Cell BfVm  |    | ANSI C     | |
 |                  | Pre-Linked Jumps  |    | Transpiler | |
 |                  +-------------------+    +------------+ |
 +----------------------------------------------------------+
```

## Module Responsibilities

| Module / File | Responsibility |
| :--- | :--- |
| `BfException.java` | Unmatched bracket coordinate, pointer underflow/overflow, and cycle-budget diagnostic exception. |
| `BfInstruction.java` | 9-opcode optimizing IR record (`ADD`, `MOVE`, `OUT`, `IN`, `JMP_ZERO`, `JMP_NONZERO`, `CLEAR`, `SCAN`, `MUL_ADD`). |
| `BfCompiler.java` | RLE contraction pass, bracket validator, peephole loop folder, jump linker, IR disassembler, and ANSI C code generator. |
| `BfVm.java` | 30,000-cell byte-tape virtual machine with pointer bounds guards and step-fuel enforcement. |
| `demo/DemoEngine.java` | Pure-Java compilation, execution, IR disassembly, and C transpilation service shared by `--demo` and TeaVM. |
| `src/teavm/java/.../WebBridge.java` | TeaVM `@JSFunctor` bridge exporting `window.jmjDemoDispatch`. |
| `cli/Main.java` | CLI entrypoint supporting `-e`, `-O0`/`--no-opt`, `--dump-ir`, `--emit-c`, `--input`, `--cells`, `--max-steps`, and `--demo`. |

## Design Decisions & Trade-offs

- **Bracket Validation Prior to Peephole Folding:** Running bracket balance validation on the RLE stream *before* collapsing `[-]` or `[->+<]` blocks preserves exact source `(line, column)` diagnostics on malformed inputs while preserving well-formed loop boundaries for the peephole recognizer.
- **Odd-Delta `CLEAR` Generalization:** Any loop `[ ADD(k) ]` where `|k|` is odd modulo `256` (`gcd(|k|, 256) == 1`) traverses `Z / 256Z` to `0` and terminates, whereas an even delta on an odd cell value loops forever; restricting `CLEAR` folding to odd deltas preserves exact non-termination semantics on `[++]`.

## Time & Space Complexity

*Note: Complexity reflects source length $N$ characters, lowered IR length $I \le N$, tape size $M$ (`30,000` default), and executed VM steps $S$.*

| Operation | Time Complexity | Space Complexity |
| :--- | :--- | :--- |
| RLE + Peephole + Jump Link Compile | $O(N)$ | $O(I)$ instructions |
| ANSI C Transpilation (`--emit-c`) | $O(I)$ | $O(I)$ C source buffer |
| Tape VM Execution ($S$ steps) | $O(S)$ bounded by `maxSteps` | $O(M)$ byte tape |

## Edge Cases Handled

- **Unsigned 8-Bit Cell Wrap-Around:** Java `byte` is signed (`-128..127`); masking `(tape[dp] & 0xFF)` on reads and comparisons so `-` from `0` wraps cleanly to `255` and `OUT` emits valid unsigned byte values.
- **Negative or Overflowing Data Pointer (`<` at `dp=0`):** Traps immediately with an explicit bounds error rather than leaking a raw Java `ArrayIndexOutOfBoundsException`.
- **Depleted Stdin Stream on `,`:** Stores `0` into `tape[dp]` upon stdin exhaustion so idiomatic `,[.,]` cat filters terminate cleanly.

## Usage & Verification Commands

```bash
# Compile with strict warnings, run JUnit 5 suite, and build executable JAR
make lint
make test
make build

# Run self-contained CLI optimizer benchmark & IR disassembly walkthrough
make demo

# Build static GitHub Pages TeaVM playground (./dist)
make build-pages

# Execute inline Brainfuck, inspect lowered IR, or transpile to C
java -jar target/ast-brainfuck.jar -e ",[.,]" --input "Hello @jmjlabs!"
java -jar target/ast-brainfuck.jar --dump-ir program.bf
java -jar target/ast-brainfuck.jar --emit-c program.bf > program.c
```

## Key Engineering Learnings

- **Superinstruction Speedups in Esoteric VMs:** In standard Brainfuck benchmarks, inner zeroing (`[-]`) and linear multiply-accumulate loops (`[->+++<]`) typically account for the majority of dynamic instruction dispatches; folding just those three idioms alongside RLE cuts dynamic VM step counts substantially even on short programs like `Hello World!`.
- **Pre-Linked `ip + 1` Jump Targets:** Linking `JMP_ZERO` directly to `closeIp + 1` and `JMP_NONZERO` directly to `openIp + 1` avoids an extra no-op increment on every loop iteration.
