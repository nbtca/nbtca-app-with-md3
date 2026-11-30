import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';
import { webcrypto } from 'node:crypto';

const script = readFileSync(new URL('../app/src/main/assets/logto-passkey.js', import.meta.url), 'utf8');

function loginPage(get, channel) {
    const page = new EventTarget();
    const statuses = [];
    let deadline;
    const context = {
        window: page,
        navigator: { credentials: { get } },
        PublicKeyCredential: { isConditionalMediationAvailable: async () => true },
        AbortController, DOMException, atob, btoa, crypto: webcrypto,
        setTimeout: callback => { deadline = callback; return 1; },
        clearTimeout: () => { deadline = undefined; }
    };
    Object.assign(page, { top: page, PublicKeyCredential: context.PublicKeyCredential, NbtcaCredential: channel,
        NbtcaPasskeyStatus: { postMessage: status => statuses.push(status) } });
    vm.runInNewContext(script, context);
    return { ...context, statuses, expire: () => deadline() };
}

test('native selection preserves the signed bytes and the Logto challenge', async () => {
    const packets = [];
    const channel = { postMessage: message => packets.push(JSON.parse(message)) };
    const page = loginPage(() => assert.fail('unexpected WebView request'), channel);
    const get = page.navigator.credentials.get({ publicKey: {
        rpId: 'auth.app.nbtca.space', challenge: new Uint8Array([255, 251]),
        allowCredentials: [{ type: 'public-key', id: new Uint8Array([1, 2]) }]
    } });
    const [packet] = packets;
    assert.equal(packet.options.challenge, '__s');
    assert.equal(packet.options.allowCredentials[0].id, 'AQI');
    const response = { id: 'AQI', rawId: 'AQI', type: 'public-key',
        response: { signature: '__s', authenticatorData: 'Aw', clientDataJSON: 'BA', userHandle: null } };
    channel.onmessage({ data: JSON.stringify({ id: packet.id, response: JSON.stringify(response) }) });
    const credential = await get;
    assert.deepEqual([...new Uint8Array(credential.response.signature)], [255, 251]);
    assert.deepEqual([...new Uint8Array(credential.response.clientDataJSON)], [4]);
    assert.equal(credential.response.userHandle, null);
});

test('manual sign-in forwards the original public-key options and returns the platform credential', async () => {
    const credential = {};
    const publicKey = { challenge: new Uint8Array([1, 2, 3]) };
    const page = loginPage(options => {
        assert.equal(options.publicKey, publicKey);
        assert.equal(options.mediation, 'required');
        return Promise.resolve(credential);
    });
    assert.equal(await page.PublicKeyCredential.isConditionalMediationAvailable(), false);
    await assert.rejects(page.navigator.credentials.get({ publicKey, mediation: 'conditional' }),
        { name: 'NotSupportedError' });
    assert.equal(await page.navigator.credentials.get({ publicKey }), credential);
    assert.deepEqual(page.statuses, ['started', 'returned']);
});

for (const reason of ['deadline', 'caller abort', 'pagehide']) {
    test(`a stuck provider releases the login form on ${reason}`, async () => {
        let signal;
        const page = loginPage(options => {
            signal = options.signal;
            return new Promise(() => {});
        });
        const caller = new AbortController();
        const request = page.navigator.credentials.get({ publicKey: {}, signal: caller.signal });
        if (reason === 'deadline') page.expire();
        if (reason === 'caller abort') caller.abort();
        if (reason === 'pagehide') page.window.dispatchEvent(new Event('pagehide'));
        await assert.rejects(request, { name: reason === 'deadline' ? 'TimeoutError' : 'AbortError' });
        assert.ok(signal.aborted);
    });
}

test('non-passkey requests pass through untouched', async () => {
    const request = { password: true };
    const page = loginPage(options => { assert.equal(options, request); return Promise.resolve('ok'); });
    assert.equal(await page.navigator.credentials.get(request), 'ok');
    assert.deepEqual(page.statuses, []);
});

test('a late response after timeout cannot complete the next attempt', async () => {
    const pending = [];
    const page = loginPage(() => new Promise(resolve => pending.push(resolve)));
    const first = page.navigator.credentials.get({ publicKey: {} });
    page.expire();
    await assert.rejects(first, { name: 'TimeoutError' });
    const retry = page.navigator.credentials.get({ publicKey: {} });
    pending[0]('old');
    pending[1]('new');
    assert.equal(await retry, 'new');
    assert.deepEqual(page.statuses, ['started', 'TimeoutError', 'started', 'returned']);
});
