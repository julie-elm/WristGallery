import { copyFileSync, existsSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
const root = fileURLToPath(new URL('./entry/src/main/', import.meta.url));
const config = JSON.parse(readFileSync(root+'config.template.json', 'utf8'));
const localId = new URL('../application-id.local', import.meta.url);
const id = existsSync(localId) ? readFileSync(localId,'utf8').trim() : config.app.bundleName.replace(/\.watch$/, '');
if (!/^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$/.test(id)) throw new Error('Invalid Android application ID in application-id.local');
config.app.bundleName = id + '.watch';
const sha = (process.argv[2] || '').replace(/:/g,'').toUpperCase();
if (!/^[0-9A-F]{64}$/.test(sha)) throw new Error('Provide the SHA-256 fingerprint of the installed Android APK signing certificate');
// Never overwrite DevEco signing settings on a second run.
const profile = new URL('./build-profile.json5', import.meta.url);
if (!existsSync(profile)) copyFileSync(new URL('./build-profile.template.json5', import.meta.url), profile);
config.module.metaData.customizeData[0].value = id + ':' + sha;
writeFileSync(root+'config.json', JSON.stringify(config,null,2)+'\n');
writeFileSync(root+'js/MainAbility/common/generatedPeer.js',
  'export default '+JSON.stringify({name:id, fingerprint:sha})+';\n');
