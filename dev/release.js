// 새 버전을 GitHub 릴리스로 올린다. 올리면 쓰고 있는 앱마다 '새 버전이 나왔어요'가 뜬다.
//   node dev/release.js [폴더]            빌드한 APK에 이름을 붙이고 소식 파일(update.json)을 만든다.
//   node dev/release.js [폴더] --publish  그 폴더에 만들어 둔 두 파일을 GitHub에 올린다. .github/workflows/release.yml이 쓴다.
// 앱은 releases/latest/download/update.json을 읽어 새 버전을 알아본다(core의 Update.kt).
const fs = require('fs'), path = require('path'), crypto = require('crypto'), { execFileSync } = require('child_process');
const root = path.join(__dirname, '..'), repo = 'baggychani/Jasoseorab-Android';
const out = path.resolve(process.argv.slice(2).find(a => !a.startsWith('--')) ?? path.join(root, 'app/build/release'));
const stop = why => { console.error(why); process.exit(1); };
const sha256 = bytes => crypto.createHash('sha256').update(bytes).digest('hex');

if (process.argv.includes('--publish')) {
  const { version, sha256: told, items } = JSON.parse(fs.readFileSync(path.join(out, 'update.json'), 'utf8')), name = `Jasoseorab-${version}.apk`;
  if (sha256(fs.readFileSync(path.join(out, name))) !== told) stop('update.json에 적힌 것과 APK가 달라요. 다시 만들어 주세요.');
  const commit = execFileSync('git', ['-C', root, 'rev-parse', 'HEAD']).toString().trim();
  const notes = items.map(i => `- **${i.title}** ${i.text}`).join('\n') + `\n\n핸드폰에서 \`${name}\`을 받아 누르면 설치돼요. 쓰던 앱 위에 설치하면 글은 그대로 남아요.`;
  // gh는 초안에 두 파일을 다 올린 다음에 공개한다. 반쯤 올라간 버전을 앱이 보는 일이 없다. 이미 있는 버전이면 멈춘다.
  execFileSync('gh', ['release', 'create', `v${version}`, path.join(out, name), path.join(out, 'update.json'), '--repo', repo, '--target', commit, '--title', `자소서랍 안드로이드 ${version}`, '--notes', notes, '--latest'], { stdio: 'inherit' });
  process.exit();
}

const from = path.join(root, 'app/build/outputs/apk/release');
const built = JSON.parse(fs.readFileSync(path.join(from, 'output-metadata.json'), 'utf8')), { versionName: version, versionCode: code, outputFile } = built.elements[0];
if (built.applicationId !== 'io.github.baggychani.jasoseorab') stop(`정식판이 아니에요: ${built.applicationId}`);
if (outputFile.includes('unsigned')) stop('서명하지 않은 APK예요. -Pjasoseorab.signing=<signing.properties가 있는 곳>을 붙여 다시 빌드해 주세요.');
const change = JSON.parse(fs.readFileSync(path.join(root, 'app/src/main/res/raw/changes.json'), 'utf8'))[0];
if (change.code !== code || change.version !== version) stop(`changes.json의 맨 위(${change.version})와 앱의 버전(${version})이 달라요.`);

const apk = fs.readFileSync(path.join(from, outputFile)), name = `Jasoseorab-${version}.apk`;
const news = { app: 'Jasoseorab-Android', version, code, size: apk.length, sha256: sha256(apk), items: change.items };
fs.mkdirSync(out, { recursive: true });
fs.writeFileSync(path.join(out, name), apk);
fs.writeFileSync(path.join(out, 'update.json'), JSON.stringify(news, null, 2) + '\n');
console.log(`${name}  ${(apk.length / 1048576).toFixed(1)}MB  ${news.sha256}`);
