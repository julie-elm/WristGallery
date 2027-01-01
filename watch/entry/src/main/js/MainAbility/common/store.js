import Hash from './hash.js';

export const ROOT = 'internal://app/';
export const MAX_IMAGE = 262144;
export const MAX_THUMB = 49152;

export function validPart(p, edge, limit) {
    return p && p.mime === 'image/jpeg' && /^[a-f0-9]{64}$/.test(p.sha256) &&
        positive(p.width, edge) && positive(p.height, edge) && positive(p.bytes, limit);
}

function positive(n, max) {
    return typeof n === 'number' && n >= 1 && n <= max && Math.floor(n) === n;
}

export function fit(w, h) {
    const k = Math.min(1, 450 / Math.sqrt(w * w + h * h));
    return { width: Math.max(1, Math.floor(w * k)), height: Math.max(1, Math.floor(h * k)) };
}

function hex(bytes) {
    let output = '';
    for (let n = 0; n < bytes.length; n++) output += ('0' + bytes[n].toString(16)).slice(-2);
    return output;
}

// Only accept baseline, 8-bit JPEG from the probe encoder. Check dimensions
// before passing the file to the watch image decoder.
function dimensions(data, spec) {
    if (data[0] !== 255 || data[1] !== 216) return false;
    let i = 2;
    while (i + 9 < data.length && data[i] === 255) {
        const marker = data[i + 1];
        const size = data[i + 2] * 256 + data[i + 3];
        if (size < 2) return false;
        if (marker === 192) return size >= 11 && data[i + 4] === 8 &&
            data[i + 5] * 256 + data[i + 6] === spec.height &&
            data[i + 7] * 256 + data[i + 8] === spec.width;
        if (marker === 218) return false;
        i += size + 2;
    }
    return false;
}

export function verify(fs, uri, spec, done) {
    const fail = () => done(false);
    fs.get({ uri, fail, success(stat) {
        if (stat.length !== spec.bytes) return fail();
        const hash = new Hash();
        function read(position) {
            const length = Math.min(4096, spec.bytes - position);
            fs.readArrayBuffer({uri, position, length, fail, success(result) {
                const bytes = result.buffer;
                if (!bytes || bytes.length !== length || (!position && !dimensions(bytes, spec))) return fail();
                hash.update(bytes);
                if (position + length < spec.bytes) return read(position + length);
                done(hex(hash.digest()) === spec.sha256);
            }});
        }
        read(0);
    }});
}

export function uriFor(slot, role) {
    return ROOT + 'gallery' + slot + role + '.jpg';
}

function indexUri(slot) { return ROOT + 'index' + slot + '.json'; }

function load(fs, slot, done) {
    const fail = () => done(null);
    fs.readText({uri: indexUri(slot), fail, success(data) {
        let rec;
        try { rec = JSON.parse(data.text); } catch (_) { return fail(); }
        if (!rec || rec.version !== 1 || rec.slot !== slot || !positive(rec.generation, 2147483647) ||
            !validPart(rec.display, 466, MAX_IMAGE) || !validPart(rec.thumbnail, 144, MAX_THUMB) ||
            typeof rec.photoId !== 'string' || rec.photoId.length !== 36) return fail();
        verify(fs, uriFor(slot, 'd'), rec.display, first => {
            if (!first) return fail();
            verify(fs, uriFor(slot, 't'), rec.thumbnail, second => done(second ? rec : null));
        });
    }});
}

export function restore(fs, done) {
    load(fs, 0, a => load(fs, 1, b => done(!b || (a && a.generation > b.generation) ? a : b)));
}

// Only the alternate slot is changed. Both copies must be verified before
// writing the index. A torn index is rejected by restore().
export function publish(fs, old, pair, cancelled, done) {
    const slot = old ? 1 - old.slot : 0;
    const rec = {version:1, slot, generation:old ? old.generation + 1 : 1,
        photoId:pair.photoId, display:pair.display, thumbnail:pair.thumbnail};
    const fail = () => done('INTERNAL_ERROR');
    function copy(role, spec, next) {
        if (cancelled()) return done('CANCELLED');
        const target = uriFor(slot, role);
        fs.copy({srcUri:ROOT + role + pair.transferId + '.jpg', dstUri:target, fail,
            success() { verify(fs, target, spec, ok => ok ? next() : done('FILE_MISMATCH')); }});
    }
    copy('d', pair.display, () => copy('t', pair.thumbnail, () => {
        if (cancelled()) return done('CANCELLED');
        const text = JSON.stringify(rec);
        fs.writeText({uri:indexUri(slot), text, append:false, fail, success() {
            fs.readText({uri:indexUri(slot), fail, success(data) {
                if (data.text !== text) return fail();
                done(null, rec);
            }});
        }});
    }));
}
