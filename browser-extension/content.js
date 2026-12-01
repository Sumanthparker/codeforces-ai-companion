(() => {
  function parseCodeforcesUrl(rawUrl) {
    let urlObj;
    try {
      urlObj = new URL(rawUrl);
    } catch {
      return { isCodeforces: false, pageType: "UNKNOWN", url: rawUrl };
    }

    if (!urlObj.hostname.endsWith("codeforces.com")) {
      return { isCodeforces: false, pageType: "NON_CODEFORCES", url: rawUrl };
    }

    const path = urlObj.pathname;

    // 1. /problemset/problem/1950/A
    let match = path.match(
      /^\/problemset\/problem\/(\d+)\/([A-Za-z0-9_]+)\/?$/,
    );
    if (match) {
      return {
        isCodeforces: true,
        pageType: "PROBLEM",
        source: "problemset",
        contestId: match[1],
        problemIndex: match[2],
        problemId: `${match[1]}${match[2]}`,
        url: rawUrl,
      };
    }

    // 2. /contest/1950/problem/A
    match = path.match(/^\/contest\/(\d+)\/problem\/([A-Za-z0-9_]+)\/?$/);
    if (match) {
      return {
        isCodeforces: true,
        pageType: "PROBLEM",
        source: "contest",
        contestId: match[1],
        problemIndex: match[2],
        problemId: `${match[1]}${match[2]}`,
        url: rawUrl,
      };
    }

    // 3. /gym/104520/problem/B
    match = path.match(/^\/gym\/(\d+)\/problem\/([A-Za-z0-9_]+)\/?$/);
    if (match) {
      return {
        isCodeforces: true,
        pageType: "PROBLEM",
        source: "gym",
        contestId: match[1],
        problemIndex: match[2],
        problemId: `${match[1]}${match[2]}`,
        url: rawUrl,
      };
    }

    // 4. /group/{groupCode}/contest/{contestId}/problem/{index}
    match = path.match(
      /^\/group\/([^/]+)\/contest\/(\d+)\/problem\/([A-Za-z0-9_]+)\/?$/,
    );
    if (match) {
      return {
        isCodeforces: true,
        pageType: "PROBLEM",
        source: "group",
        groupCode: match[1],
        contestId: match[2],
        problemIndex: match[3],
        problemId: `${match[2]}${match[3]}`,
        url: rawUrl,
      };
    }

    // 5. /profile/{handle}
    match = path.match(/^\/profile\/([^/?#]+)\/?$/);
    if (match) {
      return {
        isCodeforces: true,
        pageType: "PROFILE",
        handle: decodeURIComponent(match[1]),
        url: rawUrl,
      };
    }

    // 6. /contest/{id} (dashboard, standings, submissions, etc.)
    match = path.match(/^\/contest\/(\d+)/);
    if (match) {
      return {
        isCodeforces: true,
        pageType: "CONTEST",
        contestId: match[1],
        url: rawUrl,
      };
    }

    return {
      isCodeforces: true,
      pageType: "OTHER",
      url: rawUrl,
    };
  }

  function extractDomMetadata(baseContext) {
    if (baseContext.pageType !== "PROBLEM") {
      return baseContext;
    }

    const titleEl = document.querySelector(".problem-statement .header .title");
    const timeEl = document.querySelector(
      ".problem-statement .header .time-limit",
    );
    const memoryEl = document.querySelector(
      ".problem-statement .header .memory-limit",
    );
    const tagEls = document.querySelectorAll(".roundbox .tag-box");

    let title = titleEl ? titleEl.textContent.trim() : null;
    if (title) {
      // Remove leading "A. " prefix if present so name displays cleanly
      title = title.replace(/^[A-Za-z0-9_]+\.\s*/, "");
    }

    const cleanLimit = (el, label) => {
      if (!el) return null;
      return el.textContent.replace(label, "").trim();
    };

    const tags = [];
    let visibleRating = null;

    tagEls.forEach((el) => {
      const text = el.textContent.trim();
      if (!text) return;
      if (el.getAttribute("title") === "Difficulty" || /^\*\d+$/.test(text)) {
        visibleRating = text.replace("*", "");
      } else {
        tags.push(text);
      }
    });

    return {
      ...baseContext,
      title,
      timeLimit: cleanLimit(timeEl, "time limit per test"),
      memoryLimit: cleanLimit(memoryEl, "memory limit per test"),
      visibleRating,
      tags,
      domLoaded: true,
    };
  }

  function getPageContext() {
    const parsed = parseCodeforcesUrl(window.location.href);
    return extractDomMetadata(parsed);
  }

  // Respond to pull requests from sidebar.js
  chrome.runtime.onMessage.addListener((message, _sender, sendResponse) => {
    if (message && message.type === "GET_PAGE_CONTEXT") {
      sendResponse(getPageContext());
    }
  });

  // Push update when page finishes loading
  chrome.runtime.sendMessage(
    { type: "PAGE_CONTEXT_UPDATED", context: getPageContext() },
    () => {
      void chrome.runtime.lastError;
    },
  );
})();
