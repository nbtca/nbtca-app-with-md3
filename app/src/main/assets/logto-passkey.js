// Installed at document start on the Logto origin in the Android login WebView.
(() => {
    if (window !== window.top || !window.PublicKeyCredential || !navigator.credentials) return;

    // Android WebView supports explicit WebAuthn requests but not conditional UI.
    // Logto checks this capability before starting autofill in the background.
    if (typeof PublicKeyCredential.isConditionalMediationAvailable === 'function') {
        PublicKeyCredential.isConditionalMediationAvailable = async () => false;
    }

    const credentials = navigator.credentials;
    const originalGet = credentials.get.bind(credentials);
    const channel = window.NbtcaCredential;
    let active;
    function encode(bytes) {
        const data = ArrayBuffer.isView(bytes)
            ? new Uint8Array(bytes.buffer, bytes.byteOffset, bytes.byteLength) : new Uint8Array(bytes);
        return btoa(Array.from(data, byte => String.fromCharCode(byte)).join(''))
            .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    }
    function decode(text) {
        return Uint8Array.from(atob(text.replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0)).buffer;
    }
    if (channel) channel.onmessage = event => {
        const message = JSON.parse(event.data);
        if (!active || message.id !== active.id) return;
        if (message.error) {
            active.reject(new DOMException('Android credential request failed', message.error));
            return;
        }
        try {
            const data = JSON.parse(message.response);
            const response = data.response;
            active.resolve({
                id: data.id, rawId: decode(data.rawId), type: data.type,
                authenticatorAttachment: data.authenticatorAttachment,
                getClientExtensionResults: () => data.clientExtensionResults ?? {},
                response: {
                    authenticatorData: decode(response.authenticatorData),
                    clientDataJSON: decode(response.clientDataJSON),
                    signature: decode(response.signature),
                    userHandle: response.userHandle == null ? null : decode(response.userHandle)
                }
            });
        } catch (error) { active.reject(error); }
    };
    function platformGet(options, signal) {
        if (!channel) return originalGet({ ...options, mediation: options.mediation ?? 'required', signal });
        if (active) throw new DOMException('Credential request is pending', 'InvalidStateError');
        const id = crypto.randomUUID();
        const publicKey = options.publicKey;
        const request = { ...publicKey, challenge: encode(publicKey.challenge),
            allowCredentials: publicKey.allowCredentials?.map(c => ({ ...c, id: encode(c.id) })) };
        const cancel = () => {
            channel.postMessage(JSON.stringify({ op: 'cancel', id }));
            active?.reject(new DOMException('Cancelled', 'AbortError'));
        };
        return new Promise((resolve, reject) => {
            active = { id, resolve, reject };
            signal.addEventListener('abort', cancel, { once: true });
            channel.postMessage(JSON.stringify({ op: 'get', id, options: request }));
        }).finally(() => {
            signal.removeEventListener('abort', cancel);
            if (active?.id === id) active = undefined;
        });
    }
    credentials.get = async function (options) {
        if (!options?.publicKey) return originalGet(options);
        if (options.mediation === 'conditional') {
            throw new DOMException('Conditional UI is unavailable in WebView', 'NotSupportedError');
        }

        const controller = new AbortController();
        if (options.signal?.aborted) throw new DOMException('Cancelled', 'AbortError');
        let timer, cancel;
        try {
            const interrupted = new Promise((_, reject) => {
                cancel = () => {
                    reject(new DOMException('Cancelled', 'AbortError'));
                    controller.abort();
                };
                options.signal?.addEventListener('abort', cancel, { once: true });
                window.addEventListener('pagehide', cancel, { once: true });
                timer = setTimeout(() => {
                    reject(new DOMException('Passkey request timed out', 'TimeoutError'));
                    controller.abort();
                }, Math.min(options.publicKey.timeout || 60000, 60000));
            });
            window.NbtcaPasskeyStatus?.postMessage('started');
            const request = platformGet(options, controller.signal);
            const result = await Promise.race([request, interrupted]);
            window.NbtcaPasskeyStatus?.postMessage('returned');
            return result;
        } catch (error) {
            const known = ['TimeoutError', 'NotAllowedError', 'NotSupportedError', 'SecurityError', 'DataError', 'AbortError'];
            window.NbtcaPasskeyStatus?.postMessage(known.includes(error?.name) ? error.name : 'failed');
            throw error;
        } finally {
            clearTimeout(timer);
            options.signal?.removeEventListener('abort', cancel);
            window.removeEventListener('pagehide', cancel);
        }
    };
})();
