(function () {
  'use strict';
  if (window.top !== window || location.origin !== 'https://studio.repertica.com') return;
  const capability = __CAPABILITY__;
  const bridge = window.ReperticaDownload;
  if (!bridge) return;
  const previous = window.__reperticaBlobState;
  if (previous) {
    document.removeEventListener('click', previous.handler, true);
    if (HTMLAnchorElement.prototype.click === previous.patchedClick) HTMLAnchorElement.prototype.click = previous.nativeClick;
  }
  window.print = function () { bridge.print(capability); };

  const downloadAnchor = function (anchor) {
    if (!anchor || !anchor.hasAttribute('download') || !anchor.href.startsWith('blob:https://studio.repertica.com/')) return false;
    const filename = anchor.download || 'download';
    // Fetch immediately: the application may revoke the object URL shortly after click().
    fetch(anchor.href).then(function (response) {
      if (!response.ok) throw new Error('blob unavailable');
      return response.blob();
    }).then(async function (blob) {
      if (!bridge.begin(capability, filename, blob.type || 'application/octet-stream', blob.size)) {
        bridge.reportFailure(capability);
        return;
      }
      try {
        for (let offset = 0; offset < blob.size; offset += 24576) {
          const bytes = new Uint8Array(await blob.slice(offset, offset + 24576).arrayBuffer());
          let binary = '';
          for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
          if (!bridge.append(capability, btoa(binary))) throw new Error('transfer failed');
        }
        if (!bridge.finish(capability)) throw new Error('save unavailable');
      } catch (_) {
        bridge.cancel(capability);
      }
    }).catch(function () { bridge.reportFailure(capability); });
    return true;
  };
  const downloadHandler = function (event) {
    const anchor = event.target instanceof Element ? event.target.closest('a[download]') : null;
    if (downloadAnchor(anchor)) event.preventDefault();
  };
  // Studio also creates detached anchors and calls click() before attaching them;
  // those events never bubble to document. Intercept once before native dispatch.
  const nativeClick = HTMLAnchorElement.prototype.click;
  const patchedClick = function () {
    if (downloadAnchor(this)) return;
    return nativeClick.apply(this, arguments);
  };
  HTMLAnchorElement.prototype.click = patchedClick;
  window.__reperticaBlobState = { handler: downloadHandler, nativeClick, patchedClick };
  document.addEventListener('click', downloadHandler, true);
})();
