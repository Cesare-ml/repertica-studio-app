import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';

const source = await readFile(new URL('../app/src/main/assets/blob-download.js', import.meta.url), 'utf8');

function harness({ origin = 'https://studio.repertica.com', allowedOrigin = 'https://studio.repertica.com', iframe = false, contentLength = null, blob = new Blob(['hello'], { type: 'text/plain' }) } = {}) {
  const handlers = new Map();
  const transferred = [];
  let resolveFinished;
  const finished = new Promise(resolve => { resolveFinished = resolve; });
  let printed = 0;
  let started = 0;
  let failures = 0, blobReads = 0;
  const bridge = {
    begin(key, name, mime, size) {
      started++;
      assert.deepEqual([key, name, mime, size], ['capability', 'report.txt', blob.type, blob.size]);
      return true;
    },
    append(key, data) { assert.equal(key, 'capability'); transferred.push(Buffer.from(data, 'base64')); return true; },
    finish(key) { assert.equal(key, 'capability'); resolveFinished(); return true; },
    cancel() { throw new Error('transfer unexpectedly cancelled'); },
    reportFailure() { failures++; },
    print(key) { assert.equal(key, 'capability'); printed++; }
  };
  const window = { ReperticaDownload: bridge };
  window.top = iframe ? {} : window;
  const document = {
    addEventListener(type, handler) { handlers.set(type, handler); },
    removeEventListener(type) { handlers.delete(type); }
  };
  class Element { closest() { return this.anchor; } }
  class HTMLAnchorElement extends Element {
    hasAttribute(name) { return name === 'download' && this.download !== undefined; }
    click() { if (this.attached && handlers.has('click')) handlers.get('click')({ target: this, preventDefault() {} }); }
    closest() { return this; }
  }
  const context = { window, document, location: { origin }, Element, HTMLAnchorElement, Blob, Uint8Array, btoa,
    fetch: async () => ({ ok: true, headers: { get: () => contentLength }, blob: async () => { blobReads++; return blob; } }) };
  vm.runInNewContext(source.replace('__CAPABILITY__', JSON.stringify('capability')).replace('__STUDIO_ORIGIN__', JSON.stringify(allowedOrigin)), context);
  return { window, handlers, Element, HTMLAnchorElement, transferred, finished, printed: () => printed, started: () => started, failures: () => failures, blobReads: () => blobReads };
}

test('exports a first-party blob in bounded chunks and routes printing', async () => {
  const body = 'x'.repeat(50000);
  const h = harness({ blob: new Blob([body], { type: 'text/plain' }) });
  const element = new h.Element();
  element.anchor = { href: 'blob:https://studio.repertica.com/123', download: 'report.txt', hasAttribute: () => true };
  let prevented = false;
  h.handlers.get('click')({ target: element, preventDefault() { prevented = true; } });
  await h.finished;
  assert.equal(prevented, true);
  assert.equal(h.transferred.length, 3);
  assert.equal(Buffer.concat(h.transferred).toString(), body);
  h.window.print();
  assert.equal(h.printed(), 1);
});

test('does not install the bridge in other origins or frames', () => {
  assert.equal(harness({ origin: 'https://untrusted.example' }).handlers.size, 0);
  assert.equal(harness({ iframe: true }).handlers.size, 0);
});

test('ignores a download link to a different blob origin', () => {
  const h = harness();
  const element = new h.Element();
  element.anchor = { href: 'blob:https://untrusted.example/123', download: 'report.txt', hasAttribute: () => true };
  let prevented = false;
  h.handlers.get('click')({ target: element, preventDefault() { prevented = true; } });
  assert.equal(prevented, false);
});

test('the isolated debug origin accepts only its own first-party blobs', async () => {
  const origin = 'https://127.0.0.1:14100';
  const h = harness({ origin, allowedOrigin: origin });
  const anchor = new h.HTMLAnchorElement(); anchor.href = 'blob:' + origin + '/123'; anchor.download = 'report.txt'; anchor.click();
  await h.finished; assert.equal(Buffer.concat(h.transferred).toString(), 'hello');
  assert.equal(harness({ origin: 'https://studio.repertica.com', allowedOrigin: origin }).handlers.size, 0);
  assert.equal(harness({ origin: 'https://127.0.0.1:14101', allowedOrigin: origin }).handlers.size, 0);
  assert.equal(harness({ origin: 'http://127.0.0.1:14100', allowedOrigin: origin }).handlers.size, 0);
});

test('rejects a known oversized blob before reading the response body', async () => {
  const h = harness({ contentLength: String(64 * 1024 * 1024 + 1) });
  const anchor = new h.HTMLAnchorElement(); anchor.href = 'blob:https://studio.repertica.com/123'; anchor.download = 'report.txt'; anchor.click();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(h.blobReads(), 0); assert.equal(h.started(), 0); assert.equal(h.failures(), 1);
});

for (const attached of [false, true]) {
  test(`captures programmatic click on ${attached ? 'attached' : 'detached'} anchor exactly once`, async () => {
    const h = harness();
    const anchor = new h.HTMLAnchorElement();
    anchor.href = 'blob:https://studio.repertica.com/123';
    anchor.download = 'report.txt';
    anchor.attached = attached;
    anchor.click();
    await h.finished;
    assert.equal(h.started(), 1);
    assert.equal(Buffer.concat(h.transferred).toString(), 'hello');
  });
}
