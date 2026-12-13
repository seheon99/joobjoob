(() => {
  const channelPrefix = document.currentScript?.dataset.channelPrefix;
  const params = new URLSearchParams(window.location.search);
  window.history.replaceState(null, "", window.location.pathname);
  const state = params.get("state");

  if (channelPrefix && state && /^[a-f0-9-]{36}$/.test(state)) {
    const channel = new BroadcastChannel(channelPrefix + state);
    channel.postMessage({
      state,
      code: params.has("error") ? null : params.get("code"),
    });
    channel.close();
  }

  window.close();
})();
