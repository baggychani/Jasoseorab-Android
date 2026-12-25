'use strict';

// 핸드폰이 쓴 파일을 PC판의 실제 코드로 읽어 본다. 먼저 ./gradlew :core:test 를 돌려 core/build/pc-check 를 만든다.
//   node dev/pc-check.js <PC판 저장소 폴더>
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const path = require('node:path');

const pc = path.resolve(process.argv[2] || '../Jasoseorab');
const from = path.resolve(__dirname, '../core/build/pc-check');
const { createProjectStore } = require(path.join(pc, 'project-store.js'));
const { createListStore } = require(path.join(pc, 'list-store.js'));
const JasoseoFile = require(path.join(pc, 'public/jasoseo-file.js'));

(async () => {
  const root = path.join(from, 'data');
  const dirs = Object.fromEntries(['projects', 'history', 'backups', 'files', 'trash'].map(n => [n, path.join(root, n)]));
  const store = createProjectStore({ dirs, log: m => assert.fail(m) });
  const lists = createListStore({ root, dirs });
  const [p] = await store.listProjects();
  assert.equal(p.name, '구름빵집');
  assert.equal((await store.readHistory(p.id, p.questions[0].id)).at(-1).content, p.questions[0].content);
  assert.equal((await store.listProjectVersions(p.id)).length, 1); // 해시 이름이 맞아야 읽힌다.
  p.questions[0].content += ' 그리고 PC에서 한 줄 더.';
  assert.ok((await store.updateProject(p.id, p)).updatedAt);
  assert.equal((await lists.readList('materials')).length, 1);
  assert.equal((await lists.readTrashState('materials')).list.length, 1);
  assert.equal((await lists.readList('specs')).length, 1);
  const file = JasoseoFile.parse(await fs.readFile(path.join(from, 'export.jasoseo'), 'utf8'));
  assert.equal(file.project.questions.length, 2);
  console.log('PC판이 핸드폰의 파일을 모두 읽었어요.');
})().catch(e => { console.error(e); process.exitCode = 1; });
