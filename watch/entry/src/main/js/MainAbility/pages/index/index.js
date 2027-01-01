import fs from '@system.file';
import {receiver} from '../../common/receiver.js';
import {listen} from '../../common/link.js';
import peer from '../../common/generatedPeer.js';
import {fit, restore, uriFor} from '../../common/store.js';

let current = null;
let connection = null;

export default {
    data: {
        ready:false, hasPhoto:false, full:false, receiving:false,
        thumbnail:'', image:'', label:'', w:318, h:318, tw:144, th:144
    },
    onInit() {
        this.label = this.$t('strings.loading');
        restore(fs, rec => {
            this.showRecord(rec);
            this.ready = true;
        });
    },
    showRecord(rec) {
        current = rec;
        this.hasPhoto = !!rec;
        if (rec) {
            this.thumbnail = uriFor(rec.slot, 't');
            this.tw = rec.thumbnail.width;
            this.th = rec.thumbnail.height;
        }
    },
    receive() {
        if (!this.ready || connection) return;
        this.receiving = true;
        const state = key => { this.label = this.$t('strings.' + key); };
        state('wait');
        const handler = receiver(fs, current, text => {
            if (connection) connection.send(text);
        }, state, rec => this.showRecord(rec), peer.name + '.watch');
        connection = listen(handler, state);
    },
    back() {
        this.full = false;
        this.receiving = false;
        if (connection) connection.close();
        connection = null;
        this.ready = false;
        this.onInit();
    },
    zoom() {
        if (!current) return;
        const size = fit(current.display.width, current.display.height);
        this.w = size.width;
        this.h = size.height;
        this.image = uriFor(current.slot, 'd');
        this.full = true;
    },
    sample() {
        this.image = '/common/control.jpg';
        this.w = 318;
        this.h = 318;
        this.full = true;
    },
    onDestroy() {
        if (connection) connection.close();
        connection = null;
    }
};
