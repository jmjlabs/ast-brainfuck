(function () {
  const badge = document.getElementById("wasmStatus");
  const term = document.getElementById("terminalOut");
  const stepBadge = document.getElementById("stepBadge");
  const optEl = document.getElementById("optFlag");
  const viewEl = document.getElementById("viewMode");
  const srcEl = document.getElementById("bfInput");
  const inEl = document.getElementById("stdinInput");

  const presets = {
    hello: "++++++++[>++++[>++>+++>+++>+<<<<-]>+>+>->>+[<]<-]>>.>---.+++++++..+++.>>.<-.<.+++.------.--------.>>+.>++.",
    echo: ",[.,]",
    mul: "+++++++++++++[->+++++<]>.",
    ascii: "++++[>++++++++<-]>+[.+<-]"
  };

  document.querySelectorAll("[data-preset]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const code = presets[btn.dataset.preset];
      if (!code) return;
      srcEl.value = code;
      execute();
    });
  });

  optEl.addEventListener("change", execute);
  viewEl.addEventListener("change", execute);
  document.getElementById("runBtn").addEventListener("click", execute);

  function execute() {
    if (typeof window.jmjDemoDispatch !== "function") return;
    const res = JSON.parse(window.jmjDemoDispatch(JSON.stringify({
      source: srcEl.value,
      stdin: inEl.value,
      optimize: optEl.value,
      view: viewEl.value
    })));

    if (!res.ok) {
      stepBadge.textContent = "Compile / Runtime Trap";
      term.textContent = "BfException:\n  " + res.error;
      return;
    }

    stepBadge.textContent = res.raw_ops + " raw -> " + res.ir_ops + " IR ops";
    term.textContent = res.panel_output;
    document.getElementById("mRaw").textContent = res.raw_ops;
    document.getElementById("mIR").textContent = res.ir_ops;
    document.getElementById("mSteps").textContent = res.steps;
    document.getElementById("mDP").textContent = res.final_dp;
  }

  try {
    if (typeof main === "function") {
      main([]);
    }
    badge.textContent = "TeaVM Java AOT Active";
    badge.classList.add("ready");
    execute();
  } catch (err) {
    badge.textContent = "TeaVM Boot Error";
    term.textContent = "Failed to initialize teavm.js: " + err.message;
  }
})();
