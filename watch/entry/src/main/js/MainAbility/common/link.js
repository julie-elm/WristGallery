import engine from '@system.wearengine';
import peer from './generatedPeer.js';

// Adapter for the Lite Wearable service. Never subscribe before configuring
// the peer. Keep callbacks independent of raw platform paths and log data.
export function listen(handler, state) {
    let closed = false;
    function fail() { if (!closed) state('error'); }
    function subscribe() {
        if (closed) return;
        engine.subscribeMsg({
            success(event) {
                if (closed) return;
                if (!event || event.isRegister) state('wait');
                else if (event.isFileType) handler.incomingFile(event.file);
                else handler.message(event.message);
            }, fail
        });
    }
    function fingerprint() {
        if (closed) return;
        let failed = false;
        engine.setFingerprint({
            appName:peer.name, appCert:peer.fingerprint,
            fail() { failed = true; fail(); },
            complete() { if (!failed) subscribe(); }
        });
    }
    try {
        engine.getWearEngineVersion({sdkVersion:'3', complete(version) {
            if (closed) return;
            if (!version || !(parseInt(version.split('.').pop(),10) >= 401)) return state('unsupported');
            let failed = false;
            engine.setPackageName({
                appName:peer.name, fail() { failed = true; fail(); },
                complete() { if (!failed) fingerprint(); }
            });
        }, fail});
    } catch (_) { state('unsupported'); }
    return {
        send(message) {
            if (!closed) engine.sendMsg({deviceId:'remote',bundleName:peer.name,abilityName:'',
                message,success() {},fail});
        },
        close() {
            closed = true;
            try { engine.unsubscribeMsg(); } catch (_) {}
            handler.close();
        }
    };
}
