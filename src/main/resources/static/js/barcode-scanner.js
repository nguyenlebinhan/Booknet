(() => {
  const dialog = document.querySelector("[data-barcode-scanner-dialog]");
  if (!(dialog instanceof HTMLDialogElement)) {
    return;
  }

  const titleEl = dialog.querySelector("[data-scanner-title]");
  const cameraSelect = dialog.querySelector("[data-scanner-camera-select]");
  const viewportId = "bn-barcode-reader-region";
  const statusEl = dialog.querySelector("[data-scanner-status]");
  const chipsEl = dialog.querySelector("[data-scanner-chips]");
  const fileInput = dialog.querySelector("[data-scanner-file-input]");
  const closeButtons = dialog.querySelectorAll("[data-scanner-close]");

  let html5QrCode = null;
  let runningCameraId = null;
  let activeTargetEl = null;
  let activeMode = "replace"; // "replace" | "append"
  let activeFeedbackEl = null;
  let lastScanText = "";
  let lastScanTime = 0;
  let isTransitioning = false;

  const SUPPORTED_FORMATS = typeof Html5QrcodeSupportedFormats !== "undefined"
    ? [
        Html5QrcodeSupportedFormats.CODE_128,
        Html5QrcodeSupportedFormats.CODE_39,
        Html5QrcodeSupportedFormats.CODE_93,
        Html5QrcodeSupportedFormats.QR_CODE,
        Html5QrcodeSupportedFormats.EAN_13,
        Html5QrcodeSupportedFormats.EAN_8,
        Html5QrcodeSupportedFormats.UPC_A,
        Html5QrcodeSupportedFormats.UPC_E,
        Html5QrcodeSupportedFormats.ITF,
        Html5QrcodeSupportedFormats.CODABAR,
        Html5QrcodeSupportedFormats.DATA_MATRIX
      ]
    : undefined;

  function setStatus(message, tone = "neutral") {
    if (!statusEl) {
      return;
    }
    statusEl.textContent = message;
    statusEl.classList.remove("is-success", "is-error");
    if (tone === "success") {
      statusEl.classList.add("is-success");
    } else if (tone === "error") {
      statusEl.classList.add("is-error");
    }
  }

  function playScanBeep() {
    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (!AudioCtx) {
        return;
      }
      const ctx = new AudioCtx();
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = "sine";
      osc.frequency.setValueAtTime(1046.5, ctx.currentTime);
      gain.gain.setValueAtTime(0.08, ctx.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.001, ctx.currentTime + 0.12);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start();
      osc.stop(ctx.currentTime + 0.13);
      osc.onended = () => ctx.close().catch(() => {});
    } catch (_) {
      // Ignore audio errors if browser blocks autoplay
    }
  }

  function parseTokens(raw) {
    if (!raw) {
      return [];
    }
    return raw
      .split(/[,;\r\n\s]+/)
      .map((s) => s.trim())
      .filter((s) => s.length > 0);
  }

  function renderChips() {
    if (!chipsEl) {
      return;
    }
    chipsEl.innerHTML = "";
    if (!activeTargetEl || activeMode !== "append") {
      chipsEl.hidden = true;
      return;
    }
    const tokens = parseTokens(activeTargetEl.value);
    chipsEl.hidden = tokens.length === 0;
    tokens.forEach((code) => {
      const chip = document.createElement("span");
      chip.className = "bn-scanner-chip";
      chip.textContent = code;
      chipsEl.appendChild(chip);
    });
  }

  function showInlineFeedback(message) {
    if (!activeFeedbackEl) {
      return;
    }
    activeFeedbackEl.textContent = message;
    activeFeedbackEl.hidden = !message;
  }

  function applyScannedCode(rawCode) {
    const code = (rawCode || "").trim();
    if (!code || !activeTargetEl) {
      return false;
    }

    const now = Date.now();
    if (activeMode === "append" && code === lastScanText && now - lastScanTime < 1800) {
      return false;
    }
    lastScanText = code;
    lastScanTime = now;

    if (activeMode === "append") {
      const existing = parseTokens(activeTargetEl.value);
      const duplicate = existing.some((item) => item.toUpperCase() === code.toUpperCase());
      if (duplicate) {
        setStatus(`Already in list: ${code}. Scan another book or click Done.`, "success");
        return false;
      }
      existing.push(code);
      activeTargetEl.value = existing.join(", ");
      activeTargetEl.dispatchEvent(new Event("input", { bubbles: true }));
      activeTargetEl.dispatchEvent(new Event("change", { bubbles: true }));
      renderChips();
      playScanBeep();
      setStatus(`Added barcode: ${code} (${existing.length} total). Point at next book or click Done.`, "success");
      showInlineFeedback(`Scanned ${existing.length} barcode(s): ${existing.join(", ")}`);
      return true;
    }

    activeTargetEl.value = code;
    activeTargetEl.dispatchEvent(new Event("input", { bubbles: true }));
    activeTargetEl.dispatchEvent(new Event("change", { bubbles: true }));
    playScanBeep();
    showInlineFeedback(`Scanned from camera: ${code}`);
    closeScanner();
    activeTargetEl.focus();
    return true;
  }

  function createScannerInstance() {
    if (typeof Html5Qrcode === "undefined") {
      return null;
    }
    if (!html5QrCode) {
      const config = {
        verbose: false,
        experimentalFeatures: { useBarCodeDetectorIfSupported: true }
      };
      if (SUPPORTED_FORMATS) {
        config.formatsToSupport = SUPPORTED_FORMATS;
      }
      html5QrCode = new Html5Qrcode(viewportId, config);
    }
    return html5QrCode;
  }

  async function stopCamera() {
    if (!html5QrCode || !runningCameraId) {
      runningCameraId = null;
      return;
    }
    try {
      await html5QrCode.stop();
    } catch (_) {
      // Scanner may already be stopped
    } finally {
      runningCameraId = null;
    }
  }

  async function startCamera(cameraIdOrConstraints) {
    if (isTransitioning) {
      return;
    }
    const scanner = createScannerInstance();
    if (!scanner) {
      setStatus("Barcode scanner library failed to load. Please refresh the page.", "error");
      return;
    }

    if (!window.isSecureContext) {
      setStatus("Live camera requires HTTPS or http://localhost. You can still upload a barcode image below.", "error");
      return;
    }

    isTransitioning = true;
    try {
      await stopCamera();
      setStatus("Starting camera...", "neutral");
      const scanConfig = {
        fps: 12,
        qrbox: (viewfinderWidth, viewfinderHeight) => {
          const width = Math.max(200, Math.floor(viewfinderWidth * 0.8));
          const height = Math.max(120, Math.floor(viewfinderHeight * 0.55));
          return { width, height };
        },
        aspectRatio: 1.5
      };

      const target = cameraIdOrConstraints || { facingMode: "environment" };
      await scanner.start(
        target,
        scanConfig,
        (decodedText) => {
          applyScannedCode(decodedText);
        },
        () => {
          // Ignore per-frame decode misses
        }
      );
      runningCameraId = typeof target === "string" ? target : "__constraints__";
      setStatus("Camera ready. Hold the book barcode or QR code steadily inside the frame.");
    } catch (err) {
      const detail = err && err.message ? err.message : String(err || "Unable to access camera");
      setStatus(`Cannot start camera (${detail}). Check browser camera permission or use "Scan Image".`, "error");
    } finally {
      isTransitioning = false;
    }
  }

  async function populateAndStartCamera() {
    if (typeof Html5Qrcode === "undefined") {
      setStatus("Barcode scanner library failed to load.", "error");
      return;
    }

    if (!window.isSecureContext) {
      setStatus("Live camera requires HTTPS or http://localhost. You can still upload a barcode image below.", "error");
      return;
    }

    try {
      setStatus("Requesting camera access...", "neutral");
      const devices = await Html5Qrcode.getCameras();
      if (cameraSelect) {
        cameraSelect.innerHTML = "";
        if (devices && devices.length > 0) {
          devices.forEach((dev, index) => {
            const option = document.createElement("option");
            option.value = dev.id;
            option.textContent = dev.label || `Camera ${index + 1}`;
            cameraSelect.appendChild(option);
          });
          const preferred = devices.find((d) => /back|rear|environment/i.test(d.label || ""));
          const chosenId = preferred ? preferred.id : devices[0].id;
          cameraSelect.value = chosenId;
          cameraSelect.disabled = devices.length <= 1;
          await startCamera(chosenId);
          return;
        }
      }
      await startCamera({ facingMode: "environment" });
    } catch (_) {
      // Fallback: start directly with environment constraints so browser prompts permission
      await startCamera({ facingMode: "environment" });
    }
  }

  function closeScanner() {
    stopCamera();
    if (dialog.open) {
      dialog.close();
    }
  }

  document.addEventListener("click", (event) => {
    const trigger = event.target instanceof Element
      ? event.target.closest("[data-scan-target]")
      : null;
    if (!(trigger instanceof HTMLButtonElement)) {
      return;
    }

    const selector = trigger.dataset.scanTarget;
    const target = selector ? document.querySelector(selector) : null;
    if (!(target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement)) {
      return;
    }

    activeTargetEl = target;
    activeMode = trigger.dataset.scanMode === "append" ? "append" : "replace";
    const feedbackSelector = trigger.dataset.scanFeedback;
    activeFeedbackEl = feedbackSelector ? document.querySelector(feedbackSelector) : null;
    lastScanText = "";
    lastScanTime = 0;

    if (titleEl) {
      titleEl.textContent = trigger.dataset.scanTitle || "Scan Book Barcode";
    }
    renderChips();
    if (typeof dialog.showModal === "function") {
      dialog.showModal();
    }
    populateAndStartCamera();
  });

  if (cameraSelect instanceof HTMLSelectElement) {
    cameraSelect.addEventListener("change", () => {
      if (cameraSelect.value) {
        startCamera(cameraSelect.value);
      }
    });
  }

  if (fileInput instanceof HTMLInputElement) {
    fileInput.addEventListener("change", async () => {
      const file = fileInput.files && fileInput.files[0];
      fileInput.value = "";
      if (!file) {
        return;
      }
      const scanner = createScannerInstance();
      if (!scanner) {
        setStatus("Barcode scanner library failed to load.", "error");
        return;
      }
      try {
        await stopCamera();
        setStatus("Scanning image...", "neutral");
        const decodedText = await scanner.scanFile(file, false);
        applyScannedCode(decodedText);
      } catch (_) {
        setStatus("No readable barcode or QR code found in the selected image.", "error");
      }
    });
  }

  closeButtons.forEach((btn) => {
    btn.addEventListener("click", closeScanner);
  });

  dialog.addEventListener("click", (event) => {
    if (event.target === dialog) {
      closeScanner();
    }
  });

  dialog.addEventListener("close", () => {
    stopCamera();
  });

  window.addEventListener("beforeunload", () => {
    stopCamera();
  });
})();
