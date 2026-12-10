(function () {
    'use strict';

    var activePort = null;
    var seqCounter = 0;
    var pendingAcks = Object.create(null);

    function createPortBridge(port) {
        return {
            result: function (token, kind, id, json) {
                if (!port || port !== activePort) return;
                port.postMessage(JSON.stringify({
                    type: 'result',
                    args: [String(token), String(kind), String(id), String(json)]
                }));
            },
            event: function (token, state, detail) {
                if (!port || port !== activePort) return;
                port.postMessage(JSON.stringify({
                    type: 'event',
                    args: [String(token), String(state), String(detail || '')]
                }));
            },
            submitted: function (token, idsJson) {
                return new Promise(function (resolve) {
                    if (!port || port !== activePort) {
                        resolve(false);
                        return;
                    }
                    var seq = ++seqCounter;
                    var timer = setTimeout(function () {
                        if (pendingAcks[seq]) {
                            delete pendingAcks[seq];
                            resolve(false);
                        }
                    }, 15000);
                    pendingAcks[seq] = function (ok) {
                        clearTimeout(timer);
                        resolve(Boolean(ok));
                    };
                    port.postMessage(JSON.stringify({
                        type: 'submitted',
                        sequence: seq,
                        args: [String(token), String(idsJson)]
                    }));
                });
            }
        };
    }

    window.connectPixivTask = function (expectedNonce, onReady) {
        function onMessage(event) {
            if (event.data !== expectedNonce || !event.ports || !event.ports[0]) {
                return;
            }
            window.removeEventListener('message', onMessage);
            var port = event.ports[0];
            activePort = port;
            port.onmessage = function (replyEvent) {
                try {
                    var data = JSON.parse(replyEvent.data);
                    var cb = pendingAcks[data.sequence];
                    if (cb) {
                        delete pendingAcks[data.sequence];
                        cb(data.ok);
                    }
                } catch (_) {}
            };
            window.AndroidBridge = createPortBridge(port);
            try {
                if (typeof onReady === 'function') onReady();
            } catch (err) {
                if (window.AndroidBridge && window.AndroidBridge.event) {
                    window.AndroidBridge.event('0', 'stopped', String(err && err.message ? err.message : err));
                }
            }
        }
        window.addEventListener('message', onMessage);
        return true;
    };
})();
