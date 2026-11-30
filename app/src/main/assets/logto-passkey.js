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
            const request = originalGet({
                ...options, mediation: options.mediation ?? 'required', signal: controller.signal
            });
            const result = await Promise.race([request, interrupted]);
            window.NbtcaPasskeyStatus?.postMessage('returned');
            return result;
        } catch (error) {
            const known = ['TimeoutError', 'NotAllowedError', 'NotSupportedError', 'SecurityError', 'AbortError'];
            window.NbtcaPasskeyStatus?.postMessage(known.includes(error?.name) ? error.name : 'failed');
            throw error;
        } finally {
            clearTimeout(timer);
            options.signal?.removeEventListener('abort', cancel);
            window.removeEventListener('pagehide', cancel);
        }
    };
})();
