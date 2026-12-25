// 새 버전을 GitHub 릴리스로 올린다. 올리면 쓰고 있는 앱마다 '새 버전이 나왔어요'가 뜬다.
//   node dev/release.js [넣을 폴더]            서명된 APK와 소식 파일(update.json)만 만든다.
//   node dev/release.js [넣을 폴더] --publish  만들고 GitHub에 올린다. gh에 로그인되어 있어야 한다.
// 앱은 releases/latest/download/update.json을 읽어 새 버전을 알아본다(core의 Update.kt).
const fs = require('fs'), path = require('path'), crypto = require('crypto'), { execFileSync } = require('child_process');
const root = path.join(__dirname, '..'), repo = 'baggychani/Jasoseorab-Android';
const publish = process.argv.includes('--publish'), out = path.resolve(process.argv.slice(2).find(a => !a.startsWith('--')) ?? path.join(root, 'app/build/release'));
const stop = why => { console.error(why); process.exit(1); };

const from = path.join(root, 'app/build/outputs/apk/release');
const built = JSON.parse(fs.readFileSync(path.join(from, 'output-metadata.json'), 'utf8')), { versionName: version, versionCode: code, outputFile } = built.elements[0];
if (built.applicationId !== 'io.github.baggychani.jasoseorab') stop(`정식판이 아니에요: ${built.applicationId}`);
if (outputFile.includes('unsigned')) stop('서명하지 않은 APK예요. -Pjasoseorab.signing=<signing.properties가 있는 곳>을 붙여 다시 빌드해 주세요.');
const change = JSON.parse(fs.readFileSync(path.join(root, 'app/src/main/res/raw/changes.json'), 'utf8'))[0];
if (change.code !== code || change.version !== version) stop(`changes.json의 맨 위(${change.version})와 앱의 버전(${version})이 달라요.`);

const apk = fs.readFileSync(path.join(from, outputFile)), name = `Jasoseorab-${version}.apk`;
const news = { app: 'Jasoseorab-Android', version, code, size: apk.length, sha256: crypto.createHash('sha256').update(apk).digest('hex'), items: change.items };
fs.mkdirSync(out, { recursive: true });
fs.writeFileSync(path.join(out, name), apk);
fs.writeFileSync(path.join(out, 'update.json'), JSON.stringify(news, null, 2) + '\n');
console.log(`${name}  ${(apk.length / 1048576).toFixed(1)}MB  ${news.sha256}`);
if (!publish) process.exit();

const gh = (args, input) => { const text = execFileSync('gh', ['api', ...args], { input, maxBuffer: 1 << 26 }).toString(); return text ? JSON.parse(text) : null; };
const git = (...args) => execFileSync('git', ['-C', root, ...args]).toString().trim();
if (git('status', '--porcelain')) stop('커밋하지 않은 변경이 있어요.');
const commit = git('rev-parse', 'HEAD');
gh([`repos/${repo}/commits/${commit}`]); // GitHub에 없는 커밋이면 여기서 멈춘다.
if (gh([`repos/${repo}/releases?per_page=100`]).some(r => r.tag_name === `v${version}`)) stop(`v${version}은 이미 있어요. 올린 버전은 바꾸지 말고 새 버전으로 올려 주세요.`);
// 초안에 두 파일을 다 올린 다음에 공개한다. 반쯤 올라간 버전을 앱이 보지 못하게 한다.
const body = change.items.map(i => `- **${i.title}** ${i.text}`).join('\n') + `\n\n핸드폰에서 \`${name}\`을 받아 누르면 설치돼요. 쓰던 앱 위에 설치하면 글은 그대로 남아요.`;
const draft = gh(['-X', 'POST', `repos/${repo}/releases`, '--input', '-'], JSON.stringify({ tag_name: `v${version}`, target_commitish: commit, name: `자소서랍 안드로이드 ${version}`, body, draft: true }));
for (const [file, type] of [[name, 'application/vnd.android.package-archive'], ['update.json', 'application/json']])
  gh(['-X', 'POST', `https://uploads.github.com/repos/${repo}/releases/${draft.id}/assets?name=${file}`, '-H', `Content-Type: ${type}`, '--input', path.join(out, file)]);
const done = gh(['-X', 'PATCH', `repos/${repo}/releases/${draft.id}`, '-F', 'draft=false', '-f', 'make_latest=true']);
console.log(done.html_url);
