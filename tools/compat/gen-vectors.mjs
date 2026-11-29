// Génère core/tests/fixtures/compat.json en exécutant le code JavaScript de l'ancienne app :
// le cœur Rust doit produire exactement les mêmes résultats (empreintes de synchro, entrées,
// corps des messages, exports) et relire ses données chiffrées.
//
// Usage : node tools/compat/gen-vectors.mjs [chemin de l'ancienne app]
// (par défaut ../FluxerHooks-Desktop-beta-0.0.5). Nécessite Node 22.18+ (TypeScript natif).
import { mkdtempSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import crypto from 'node:crypto';

const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(here, '../..');
const old = path.resolve(process.argv[2] ?? path.join(root, '../FluxerHooks-Desktop-beta-0.0.5'));

// Copie des sources utiles, avec des imports relatifs explicites (.ts) pour Node.
const FILES = ['link/config.ts', 'link/model.ts', 'utils/payload.ts', 'utils/factory.ts', 'utils/parse.ts'];
const tmp = mkdtempSync(path.join(tmpdir(), 'fh-compat-'));
writeFileSync(path.join(tmp, 'package.json'), '{"type":"module"}');
for (const f of FILES) {
  const src = readFileSync(path.join(old, 'src', f), 'utf8').replace(/from '(\.\.?\/[^']+)'/g, (m, p) => (p.endsWith('/types') ? m : `from '${p}.ts'`));
  mkdirSync(path.dirname(path.join(tmp, f)), { recursive: true });
  writeFileSync(path.join(tmp, f), src);
}
const load = (f) => import(pathToFileURL(path.join(tmp, f)).href);
const model = await load('link/model.ts');
const payload = await load('utils/payload.ts');
const factory = await load('utils/factory.ts');

/* ---------- Empreintes ---------- */

const hashValues = [
  null,
  0,
  -1.5,
  'é🎮 \u001f "guillemets" \\ /',
  { a: 1, b: [true, null, 'x'], c: { nested: 2.25 } },
  { z: 'ordre', a: 'conservé' },
  [{ id: 'k1', name: 'Sauvegarde', state: { messages: [{ content: '**Salut** ||spoiler||' }] } }],
];
const hashes = hashValues.map((value) => ({ value, hash: model.hashOf(value) }));

/* ---------- Entrées de synchro ---------- */

const raws = [
  ['fluxerhooks:backups:v1', JSON.stringify([{ id: 'a', n: 1 }, { id: 7, n: 2 }, { n: 3 }])],
  ['fluxerhooks:folders:v1', JSON.stringify({ pas: 'une liste' })],
  ['fluxerhooks:settings:v1', JSON.stringify({ theme: 'dark', instance: 'https://moi', wallpaper: { uri: 'file:///x.jpg', dim: 0.5 }, radius: 12 })],
  ['fluxerhooks:automation-log:v1', JSON.stringify([{ at: '2026-11-28T10:00:00.000Z', name: 'A', result: 'ok' }])],
  ['fluxerhooks:history:v1', JSON.stringify({ entries: [{ id: 1, at: 20, state: { a: 1 } }, { id: 'b', at: 10, state: { b: 2 } }, { at: 5 }], cursor: 1 })],
  ['fluxerhooks:templates:v1', 'pas du JSON'],
];
const entries = raws.map(([key, raw]) => ({ key, raw, entries: model.entriesOf(key, raw) }));

const values = [
  ['fluxerhooks:backups:v1', { 'backups#a': { id: 'a' }, 'backups#new': { id: 'new' }, 'backups#b': { id: 'b' }, 'backups#order': ['b', 'a', 'gone', 'a'] }, null],
  ['fluxerhooks:settings:v1', { settings: { theme: 'light', wallpaper: { uri: null, dim: 0.2 } } }, JSON.stringify({ instance: 'https://moi', wallpaper: { uri: 'app://fluxerhooks/userfiles/bg.jpg' } })],
  ['fluxerhooks:settings:v1', { settings: { theme: 'light' } }, JSON.stringify({ wallpaper: { uri: 'content://x' } })],
  ['fluxerhooks:history:v1', { 'history#1': { id: 1, at: 30, state: { a: 1 } }, 'history#2': { id: 2, at: 10, state: { b: 1 } }, 'history#3': { id: 3, at: 20, state: null } }, JSON.stringify({ entries: [], cursor: 4 })],
  ['fluxerhooks:automation-log:v1', {}, null],
];
const rebuilt = values.map(([key, ents, local]) => ({ key, entries: ents, local, value: model.valueOf(key, ents, local) ?? null }));

/* ---------- Corps des messages ---------- */

function sampleMessages() {
  const a = factory.newMessage();
  a.content = 'Bonjour **monde** 👋';
  a.username = '  Annonces ';
  a.avatar_url = 'https://cdn.example/a.png';
  a.mentions = 'users_roles';
  a.suppressEmbeds = true;
  a.reply_to = ' 123456789 ';
  const e = factory.newEmbed();
  e.title = 'Titre';
  e.url = ' https://fluxer.app ';
  e.description = 'Description\nsur deux lignes';
  e.color = 0x4641d9;
  e.timestamp = '2026-11-28T10:00:00.000Z';
  e.author = { name: 'Auteur', url: '', icon_url: ' https://cdn.example/i.png ' };
  e.thumbnail = { url: 'attachment://thumb.png' };
  e.image = { url: 'https://cdn.example/big.png' };
  e.footer = { text: 'Pied', icon_url: '' };
  e.fields = [
    { id: 'f1', name: 'Nom', value: '', inline: true },
    { id: 'f2', name: '', value: '', inline: false },
    { id: 'f3', name: '  ', value: 'Valeur', inline: false },
  ];
  const onlyColor = factory.newEmbed();
  onlyColor.color = 255;
  a.embeds = [e, onlyColor];
  a.attachments = [
    { id: 'x1', uri: '/tmp/thumb.png', name: 'thumb.png', mimeType: 'image/png', size: 10, spoiler: false, description: 'Vignette', embedRef: { embedId: e.id, slot: 'thumbnail' } },
    { id: 'x2', uri: '/tmp/unused.png', name: 'unused.png', mimeType: 'image/png', size: 10, spoiler: false, description: '', embedRef: { embedId: e.id, slot: 'image' } },
    { id: 'x3', uri: '/tmp/doc.pdf', name: 'doc.pdf', mimeType: 'application/pdf', size: 99, spoiler: true, description: '' },
    { id: 'x4', uri: '/tmp/SPOILER_s.png', name: 'SPOILER_s.png', mimeType: 'image/png', size: 1, spoiler: true, description: '' },
  ];

  const b = factory.newMessage();
  b.threadMode = 'forum_post';
  b.thread_name = ' Nouveau post ';
  b.applied_tags = ['111', '222'];
  b.mentions = 'all';
  b.suppressNotifications = true;

  const c = factory.newMessage();
  c.content = '   ';
  c.threadMode = 'thread';
  c.thread_id = '987654321';
  c.reference = 'https://web.fluxer.app/channels/1/2/3';
  return [a, b, c];
}

const messages = sampleMessages();
const payloads = messages.map((m) => ({ message: m, create: payload.messageToPayload(m, false), edit: payload.messageToPayload(m, true) }));
const state = { targets: [factory.newTarget('https://api.fluxer.app/webhooks/123456/abcdefghijklmnop')], messages };
const exports = { state, withTargets: payload.exportState(state, true), withoutTargets: payload.exportState(state, false) };

/* ---------- Chiffrement (mêmes formats que link/crypto.ts et secretsTransfer.ts) ---------- */

const b64url = (b) => Buffer.from(b).toString('base64url');
function seal(key, obj, aad) {
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv('aes-256-gcm', key, iv);
  c.setAAD(Buffer.from(aad, 'utf8'));
  const data = Buffer.concat([c.update(JSON.stringify(obj), 'utf8'), c.final(), c.getAuthTag()]);
  return `${b64url(iv)}.${b64url(data)}`;
}
const linkKey = crypto.randomBytes(32);
const linkObj = { d: 'device-1', idx: { 'backups#a': { h: 'abc:3', t: 1764324000000 } }, s: null, ts: 1764324000000, texte: 'é🎮' };
const link = { key: b64url(linkKey), aad: '/fluxerhooks/sync/index', obj: linkObj, sealed: seal(linkKey, linkObj, '/fluxerhooks/sync/index') };

function sealSecrets(values, password, iter) {
  const salt = crypto.randomBytes(16);
  const iv = crypto.randomBytes(12);
  const key = crypto.pbkdf2Sync(Buffer.from(password, 'utf8'), salt, iter, 32, 'sha256');
  const c = crypto.createCipheriv('aes-256-gcm', key, iv);
  const data = Buffer.concat([c.update(JSON.stringify(values), 'utf8'), c.final(), c.getAuthTag()]);
  return { v: 1, kdf: 'pbkdf2-sha256', iter, salt: salt.toString('base64'), iv: iv.toString('base64'), data: data.toString('base64') };
}
const secretValues = { fluxerhooks_user_token: 'user.token.é', fluxerhooks_acct_42: 'acct-token', autre_cle: 'ignorée' };
const secrets = { password: 'Mot de passe 🔑', values: secretValues, sealed: sealSecrets(secretValues, 'Mot de passe 🔑', 120_000) };

/* ---------- Écriture ---------- */

const out = path.join(root, 'core/tests/fixtures/compat.json');
mkdirSync(path.dirname(out), { recursive: true });
writeFileSync(out, JSON.stringify({ source: path.basename(old), hashes, entries, rebuilt, payloads, exports, link, secrets }, null, 2) + '\n');
rmSync(tmp, { recursive: true, force: true });
console.log(`Vecteurs écrits dans ${path.relative(process.cwd(), out)} (source : ${old})`);
