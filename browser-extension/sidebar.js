const API_BASE = "http://localhost:8081/api";

const els = {
  handleInput: document.getElementById("handle-input"),
  syncBtn: document.getElementById("sync-btn"),
  refreshBtn: document.getElementById("refresh-btn"),
  pageBadge: document.getElementById("page-badge"),
  backendBadge: document.getElementById("backend-badge"),
  toast: document.getElementById("toast"),
  problemView: document.getElementById("problem-view"),
  cfOtherView: document.getElementById("cf-other-view"),
  nonCfView: document.getElementById("non-cf-view"),
  problemId: document.getElementById("problem-id"),
  problemRating: document.getElementById("problem-rating"),
  problemTitle: document.getElementById("problem-title"),
  problemRelDiff: document.getElementById("problem-rel-diff"),
  problemAttempts: document.getElementById("problem-attempts"),
  problemTags: document.getElementById("problem-tags"),
  predBadge: document.getElementById("pred-badge"),
  predSummary: document.getElementById("pred-summary"),
  predDisclaimer: document.getElementById("pred-disclaimer"),
  featureBreakdown: document.getElementById("feature-breakdown"),
  problemInsights: document.getElementById("problem-insights"),
  cfOtherTitle: document.getElementById("cf-other-title"),
  cfOtherDesc: document.getElementById("cf-other-desc"),
  analyticsContent: document.getElementById("analytics-content"),
  reloadAnalyticsBtn: document.getElementById("reload-analytics-btn"),
  lrInput: document.getElementById("lr-input"),
  epochsInput: document.getElementById("epochs-input"),
  trainBtn: document.getElementById("train-btn"),
  mlMetrics: document.getElementById("ml-metrics"),
  loadRecsBtn: document.getElementById("load-recs-btn"),
  recsList: document.getElementById("recs-list")
};

let backendOnline = false;

function getHandle() {
  return (els.handleInput.value || "Sumanth_019").trim();
}

function showToast(msg) {
  els.toast.textContent = msg;
  els.toast.classList.remove("hidden");
  setTimeout(() => els.toast.classList.add("hidden"), 4500);
}

// Tab switching
document.querySelectorAll(".tab-btn").forEach((btn) => {
  btn.addEventListener("click", () => {
    document.querySelectorAll(".tab-btn").forEach((b) => b.classList.remove("active"));
    document.querySelectorAll(".tab-panel").forEach((p) => p.classList.add("hidden"));
    btn.classList.add("active");
    document.getElementById(`tab-${btn.dataset.tab}`).classList.remove("hidden");

    if (btn.dataset.tab === "analytics" && backendOnline) loadAnalytics();
    if (btn.dataset.tab === "ml" && backendOnline) {
      loadMlStatus();
      loadRecommendations();
    }
  });
});

async function apiFetch(path, options = {}) {
  const res = await fetch(`${API_BASE}${path}`, options);
  const data = await res.json();
  if (!res.ok) {
    throw new Error(data.error || `HTTP ${res.status}`);
  }
  return data;
}

async function checkBackendHealth() {
  try {
    await apiFetch("/health");
    backendOnline = true;
    els.backendBadge.textContent = "Backend: Online";
    els.backendBadge.className = "badge badge-ok";
  } catch {
    backendOnline = false;
    els.backendBadge.textContent = "Backend: Offline";
    els.backendBadge.className = "badge badge-err";
  }
}

function hideProblemViews() {
  els.problemView.classList.add("hidden");
  els.cfOtherView.classList.add("hidden");
  els.nonCfView.classList.add("hidden");
}

function fallbackParseUrl(rawUrl) {
  if (!rawUrl) return { isCodeforces: false, pageType: "NON_CODEFORCES" };
  try {
    const u = new URL(rawUrl);
    if (!u.hostname.endsWith("codeforces.com")) {
      return { isCodeforces: false, pageType: "NON_CODEFORCES" };
    }
    const m =
      u.pathname.match(/^\/problemset\/problem\/(\d+)\/([A-Za-z0-9_]+)/) ||
      u.pathname.match(/^\/contest\/(\d+)\/problem\/([A-Za-z0-9_]+)/) ||
      u.pathname.match(/^\/gym\/(\d+)\/problem\/([A-Za-z0-9_]+)/);
    if (m) {
      return {
        isCodeforces: true,
        pageType: "PROBLEM",
        contestId: m[1],
        problemIndex: m[2],
        problemId: `${m[1]}${m[2]}`
      };
    }
    return { isCodeforces: true, pageType: "OTHER" };
  } catch {
    return { isCodeforces: false, pageType: "NON_CODEFORCES" };
  }
}

async function renderProblemContext(context) {
  hideProblemViews();

  if (!context || !context.isCodeforces) {
    els.pageBadge.textContent = "Outside CF";
    els.nonCfView.classList.remove("hidden");
    return;
  }

  if (context.pageType !== "PROBLEM") {
    els.pageBadge.textContent = context.pageType === "PROFILE" ? "Profile" : "Codeforces";
    els.cfOtherView.classList.remove("hidden");
    els.cfOtherTitle.textContent = context.handle ? `Profile: ${context.handle}` : "Codeforces Page";
    return;
  }

  els.pageBadge.textContent = "Problem";
  els.problemView.classList.remove("hidden");
  els.problemId.textContent = `Problem ${context.problemId}`;
  els.problemTitle.textContent = context.title || `Problem ${context.problemId}`;
  els.problemRating.textContent = context.visibleRating ? `Rating: ${context.visibleRating}` : "Rating: --";

  if (!backendOnline) {
    els.problemRelDiff.textContent = "Start Java backend (localhost:8081) for ML & history.";
    return;
  }

  try {
    const intel = await apiFetch(
      `/problems/${encodeURIComponent(getHandle())}/${context.contestId}/${encodeURIComponent(context.problemIndex)}`
    );

    els.problemTitle.textContent = intel.name || els.problemTitle.textContent;
    els.problemRating.textContent = intel.rating ? `Rating: ${intel.rating}` : "Rating: Unrated";
    els.problemRelDiff.textContent = `Difficulty: ${intel.relativeDifficulty}`;
    els.problemAttempts.textContent = intel.alreadySolved
      ? `Solved (${intel.previousAttempts} submission(s))`
      : `Attempts: ${intel.previousAttempts} | Similar-rating success: ${(intel.similarRatingSuccessRate * 100).toFixed(0)}%`;

    els.problemTags.innerHTML = "";
    (intel.tags || []).forEach((tag) => {
      const chip = document.createElement("span");
      chip.className = "tag-chip";
      const rate = intel.topicSolveRates && intel.topicSolveRates[tag] != null
        ? ` (${(intel.topicSolveRates[tag] * 100).toFixed(0)}%)`
        : "";
      chip.textContent = `${tag}${rate}`;
      els.problemTags.appendChild(chip);
    });

    const pred = intel.prediction;
    if (pred && pred.modelTrained) {
      els.predBadge.textContent = pred.predictedLabel === 1 ? "SOLVE LIKELY (1)" : "CHALLENGING (0)";
      els.predBadge.className = pred.predictedLabel === 1 ? "badge badge-ok" : "badge badge-warn";
      els.predSummary.textContent = `${pred.summary} [z = ${pred.rawScoreZ.toFixed(3)}]`;
      els.predDisclaimer.textContent = pred.calibrationDisclaimer;
    } else {
      els.predBadge.textContent = "Untrained";
      els.predBadge.className = "badge badge-muted";
      els.predSummary.textContent = pred ? pred.summary : "Train Perceptron first.";
      els.predDisclaimer.textContent = "";
    }

    els.featureBreakdown.innerHTML = "";
    (pred?.featureBreakdown || []).forEach((f) => {
      const row = document.createElement("div");
      row.className = "feature-row";
      row.innerHTML = `<span>${f.name}</span><span>x=${f.value.toFixed(2)} | w=${f.weight.toFixed(2)}</span>`;
      els.featureBreakdown.appendChild(row);
    });

    els.problemInsights.innerHTML = "";
    (intel.insights || []).forEach((text) => {
      const li = document.createElement("li");
      li.textContent = text;
      els.problemInsights.appendChild(li);
    });
  } catch (err) {
    els.problemRelDiff.textContent = err.message;
  }
}

async function loadAnalytics() {
  try {
    const d = await apiFetch(`/analytics/${encodeURIComponent(getHandle())}`);
    const strong = d.strongestTopics.map((t) => `${t.tag} (${(t.solveRate * 100).toFixed(0)}%)`).join(", ") || "N/A";
    const weak = d.weakestTopics.map((t) => `${t.tag} (${(t.solveRate * 100).toFixed(0)}%)`).join(", ") || "N/A";

    els.analyticsContent.innerHTML = `
      <div class="stat-grid">
        <div class="stat-box"><div class="stat-val">${d.profile.currentRating}</div><div class="stat-lbl">Rating (Max ${d.profile.maxRating})</div></div>
        <div class="stat-box"><div class="stat-val">${d.distinctProblemsSolved} / ${d.distinctProblemsAttempted}</div><div class="stat-lbl">Problems Solved</div></div>
        <div class="stat-box"><div class="stat-val">${(d.submissionSuccessRate * 100).toFixed(1)}%</div><div class="stat-lbl">AC Rate (${d.acceptedSubmissions}/${d.totalSubmissions})</div></div>
        <div class="stat-box"><div class="stat-val">${d.avgAttemptsBeforeAcceptance.toFixed(2)}</div><div class="stat-lbl">Avg Attempts / AC</div></div>
      </div>
      <p class="meta-row"><strong>Recent 20 problems:</strong> ${(d.recentProblemSolveRate * 100).toFixed(0)}% solved</p>
      <p class="meta-row"><strong>Strongest topics:</strong> ${strong}</p>
      <p class="meta-row"><strong>Weakest topics:</strong> ${weak}</p>
    `;
  } catch (err) {
    els.analyticsContent.innerHTML = `<p class="muted-small">${err.message}</p>`;
  }
}

function renderMlMetrics(m) {
  if (!m || (!m.trained && !m.weights)) {
    els.mlMetrics.innerHTML = `<p class="muted-small">Model not trained yet.</p>`;
    return;
  }
  const testAcc = m.testMetrics ? m.testMetrics.accuracy : m.testAccuracy;
  const baseAcc = m.testMetrics ? m.testMetrics.majorityBaselineAccuracy : m.baselineAccuracy;
  const prec = m.testMetrics ? m.testMetrics.precision : m.testPrecision;
  const rec = m.testMetrics ? m.testMetrics.recall : m.testRecall;

  let weightsHtml = "";
  (m.featureNames || []).forEach((name, i) => {
    weightsHtml += `<div class="feature-row"><span>${name}</span><span>w = ${m.weights[i].toFixed(4)}</span></div>`;
  });

  els.mlMetrics.innerHTML = `
    <div class="stat-grid">
      <div class="stat-box"><div class="stat-val">${(testAcc * 100).toFixed(1)}%</div><div class="stat-lbl">Test Acc (Unseen)</div></div>
      <div class="stat-box"><div class="stat-val">${(baseAcc * 100).toFixed(1)}%</div><div class="stat-lbl">Majority Baseline</div></div>
      <div class="stat-box"><div class="stat-val">${(prec * 100).toFixed(1)}%</div><div class="stat-lbl">Precision</div></div>
      <div class="stat-box"><div class="stat-val">${(rec * 100).toFixed(1)}%</div><div class="stat-lbl">Recall</div></div>
    </div>
    <p class="muted-small">Bias b = ${m.bias.toFixed(4)} | Split: ${m.trainSize} train / ${m.testSize} test</p>
    <div class="feature-list">${weightsHtml}</div>
  `;
}

async function loadMlStatus() {
  try {
    const status = await apiFetch(`/ml/status/${encodeURIComponent(getHandle())}`);
    renderMlMetrics(status);
  } catch (err) {
    els.mlMetrics.innerHTML = `<p class="muted-small">${err.message}</p>`;
  }
}

async function loadRecommendations() {
  try {
    const recs = await apiFetch(`/recommendations/${encodeURIComponent(getHandle())}?limit=5`);
    if (!recs.length) {
      els.recsList.innerHTML = `<p class="muted-small">No unsolved recommendations in range.</p>`;
      return;
    }
    els.recsList.innerHTML = recs.map((r) => `
      <div class="rec-item">
        <a class="rec-link" href="${r.url}" target="_blank">${r.problemKey} — ${r.name} (${r.rating || "?"})</a>
        <p class="muted-small">${r.reason}${r.perceptronLabel != null ? ` | Perceptron: ${r.perceptronLabel} (z=${r.perceptronScoreZ.toFixed(2)})` : ""}</p>
      </div>
    `).join("");
  } catch (err) {
    els.recsList.innerHTML = `<p class="muted-small">${err.message}</p>`;
  }
}

async function syncActiveTab() {
  await checkBackendHealth();
  try {
    const [activeTab] = await chrome.tabs.query({ active: true, currentWindow: true });
    if (!activeTab) {
      renderProblemContext(null);
      return;
    }
    chrome.tabs.sendMessage(activeTab.id, { type: "GET_PAGE_CONTEXT" }, (resp) => {
      if (chrome.runtime.lastError || !resp) {
        renderProblemContext(fallbackParseUrl(activeTab.url));
      } else {
        renderProblemContext(resp);
      }
    });
  } catch {
    renderProblemContext(null);
  }
}

els.syncBtn.addEventListener("click", async () => {
  els.syncBtn.disabled = true;
  els.syncBtn.textContent = "Syncing...";
  try {
    const res = await apiFetch(`/sync/${encodeURIComponent(getHandle())}`, { method: "POST" });
    showToast(`Synced ${res.handle}: +${res.newSubmissionsSaved} new subs (${res.totalSubmissionsInDb} total).`);
    await syncActiveTab();
  } catch (err) {
    showToast(`Sync failed: ${err.message}`);
  } finally {
    els.syncBtn.disabled = false;
    els.syncBtn.textContent = "Sync";
  }
});

els.trainBtn.addEventListener("click", async () => {
  els.trainBtn.disabled = true;
  try {
    const lr = parseFloat(els.lrInput.value) || 0.05;
    const epochs = parseInt(els.epochsInput.value, 10) || 50;
    const report = await apiFetch(
      `/ml/train/${encodeURIComponent(getHandle())}?learningRate=${lr}&epochs=${epochs}`,
      { method: "POST" }
    );
    renderMlMetrics(report);
    showToast(`Trained on ${report.trainSize} episodes; Test Acc = ${(report.testMetrics.accuracy * 100).toFixed(1)}%`);
    await syncActiveTab();
  } catch (err) {
    showToast(`Training error: ${err.message}`);
  } finally {
    els.trainBtn.disabled = false;
  }
});

els.refreshBtn.addEventListener("click", syncActiveTab);
els.reloadAnalyticsBtn.addEventListener("click", loadAnalytics);
els.loadRecsBtn.addEventListener("click", loadRecommendations);

chrome.runtime.onMessage.addListener((message) => {
  if (message && (message.type === "TAB_CHANGED" || message.type === "PAGE_CONTEXT_UPDATED")) {
    syncActiveTab();
  }
});

syncActiveTab();
