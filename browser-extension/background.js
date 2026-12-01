// Enable opening/closing the side panel by clicking the extension toolbar icon.
async function configureSidePanel() {
  try {
    await chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true });
  } catch (error) {
    console.error("Failed to configure side panel behavior:", error);
  }
}

chrome.runtime.onInstalled.addListener(() => {
  configureSidePanel();
});

chrome.runtime.onStartup.addListener(() => {
  configureSidePanel();
});

// Notify the sidebar when the active tab changes or finishes loading a new URL.
function notifySidebarTabChanged(tabId) {
  chrome.runtime.sendMessage({ type: "TAB_CHANGED", tabId }, () => {
    // Ignore error when the side panel is currently closed (no active listener).
    void chrome.runtime.lastError;
  });
}

chrome.tabs.onActivated.addListener(({ tabId }) => {
  notifySidebarTabChanged(tabId);
});

chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  if (tab.active && (changeInfo.status === "complete" || changeInfo.url)) {
    notifySidebarTabChanged(tabId);
  }
});
