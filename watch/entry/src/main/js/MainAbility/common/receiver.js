import {ROOT, MAX_IMAGE, MAX_THUMB, publish, validPart} from './store.js';

function uuid(s) {
    return typeof s === 'string' && /^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/.test(s);
}

// Correlation only. Device authentication is handled by the Wear Engine SDK.
function messageId() {
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c =>
        (c === 'x' ? Math.floor(Math.random()*16) : 8 + Math.floor(Math.random()*4)).toString(16));
}

export function receiver(fs, initial, send, status, saved, watchBundle) {
    let record = initial;
    let session = '';
    let batch = null;
    let pair = null;
    let commit = null;
    let writing = false;
    let stopped = false;
    let cancel = null;
    let result = '';
    let last = null;
    const files = {d:false, t:false};
    const prefix = 'app/ace/data/' + watchBundle + '/';

    function answer(req, type, body) {
        body.replyTo = req.messageId;
        const text = JSON.stringify({protocol:1, type, messageId:messageId(), sessionId:req.sessionId, payload:body});
        last = {id:req.messageId, session:req.sessionId, request:JSON.stringify(req), text};
        if (!stopped) send(text);
    }
    function error(req, code) {
        answer(req, 'ERROR', {code});
        if (!stopped) status(code === 'FILE_MISMATCH' ? 'mismatch' : 'error');
    }
    function cleanup() {
        if (pair) {
            for (let i=0; i<2; i++) {
                const uri = ROOT + (i ? 't' : 'd') + pair.transferId + '.jpg';
                fs.delete({uri, fail() {}});
            }
        }
        pair = null;
        commit = null;
        files.d = files.t = false;
    }
    function cancelled() {
        if (cancel) answer(cancel, 'CANCEL_ACK', {batchId:batch.batchId, stored:result ? 1 : 0});
        cleanup();
        batch = cancel = null;
        if (!stopped) status('cancelled');
    }
    function complete() {
        if (!commit || writing || !files.t || !files.d || stopped) return;
        writing = true;
        const previous = record;
        publish(fs, previous, pair, () => stopped || !!cancel, (code, rec) => {
            writing = false;
            if (rec) {
                record = rec;
                result = previous ? 'REPLACED' : 'STORED';
                if (!stopped) saved(record);
            }
            if (stopped || cancel) return cancelled();
            if (code) {
                error(commit, code);
                cleanup();
                batch = null;
                return;
            }
            answer(commit, 'PHOTO_ACK', {batchId:batch.batchId, photoId:pair.photoId,
                transferId:pair.transferId, status:result});
            cleanup();
            status('stored');
        });
    }
    function incomingFile(path) {
        if (!pair || writing || stopped) return;
        for (let i=0; i<2; i++) {
            const role = i ? 't' : 'd';
            const name = role + pair.transferId + '.jpg';
            if (path === ROOT + name || path === prefix + name) {
                files[role] = true;
                complete();
                return;
            }
        }
    }
    function message(text) {
        if (stopped || typeof text !== 'string' || text.length > 1024 || /[^ -~]/.test(text)) return;
        let req;
        try { req = JSON.parse(text); } catch (_) { return; }
        if (!req || !uuid(req.sessionId) || !uuid(req.messageId)) return;
        if (req.protocol !== 1) return error(req, 'UNSUPPORTED_VERSION');
        if (last && last.id === req.messageId && last.session === req.sessionId) {
            if (last.request === JSON.stringify(req)) send(last.text);
            return;
        }
        const data = req.payload;
        if (!data || typeof data !== 'object' || Array.isArray(data)) return error(req,'INVALID_MESSAGE');
        if (req.type === 'HELLO') {
            if (writing) return error(req,'WATCH_BUSY');
            if (!(data.minProtocol === 1 && data.maxProtocol === 1)) return error(req,'UNSUPPORTED_VERSION');
            cleanup();
            batch = cancel = null;
            result = '';
            session = req.sessionId;
            status('connected');
            return answer(req,'HELLO_ACK',{protocol:1,appVersion:'0.1.0',ready:true,requiresScreen:true,
                types:['image/jpeg'],maxDisplayBytes:MAX_IMAGE,maxThumbnailBytes:MAX_THUMB,maxCount:1});
        }
        if (req.sessionId !== session) return;
        if (req.type === 'CANCEL_BATCH' && batch && data.batchId === batch.batchId) {
            cancel = req;
            if (!writing) cancelled();
            return;
        }
        if (writing) return error(req,'WATCH_BUSY');
        if (req.type === 'STATE_QUERY') {
            if (data.cursor !== null || data.limit !== 1) return error(req, 'INVALID_MESSAGE');
            const entries = record ? [{photoId:record.photoId,sha256:record.display.sha256,
                position:0,totalBytes:record.display.bytes+record.thumbnail.bytes}] : [];
            return answer(req,'STATE_REPLY',{entries,nextCursor:null});
        }
        if (req.type === 'BATCH_BEGIN') {
            if (batch) return error(req,'WATCH_BUSY');
            if (!uuid(data.batchId) || data.count !== 1 || !(data.totalBytes > 0 &&
                data.totalBytes <= MAX_IMAGE + MAX_THUMB)) return error(req,'INVALID_MESSAGE');
            batch = data;
            result = '';
            return answer(req,'BATCH_BEGIN_ACK',{batchId:batch.batchId,ready:true});
        }
        if (req.type !== 'PHOTO_BEGIN' && req.type !== 'PHOTO_COMMIT' && req.type !== 'BATCH_END')
            return error(req,'UNSUPPORTED_MESSAGE');
        if (!batch || batch.batchId !== data.batchId) return error(req,'INVALID_MESSAGE');
        if (req.type === 'PHOTO_BEGIN') {
            if (pair || result || !uuid(data.photoId) || typeof data.transferId !== 'string' ||
                !/^[a-f0-9]{32}$/.test(data.transferId) || data.position !== 0 ||
                !validPart(data.display,466,MAX_IMAGE) || !validPart(data.thumbnail,144,MAX_THUMB) ||
                batch.totalBytes !== data.display.bytes + data.thumbnail.bytes)
                return error(req,'INVALID_MESSAGE');
            pair = data;
            status('receiving');
            return;
        }
        if (req.type === 'PHOTO_COMMIT') {
            if (!pair || data.photoId !== pair.photoId || data.transferId !== pair.transferId)
                return error(req,'INVALID_MESSAGE');
            commit = req;
            return complete();
        }
        if (!result) return error(req,'INVALID_MESSAGE');
        answer(req,'BATCH_END_ACK',{batchId:batch.batchId, stored:result === 'STORED' ? 1 : 0,
            replaced:result === 'REPLACED' ? 1 : 0, alreadyPresent:0});
        batch = null;
    }
    return {message, incomingFile, close() {
        stopped = true;
        if (!writing) cleanup();
    }};
}
