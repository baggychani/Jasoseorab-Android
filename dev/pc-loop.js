'use strict';

// PC판의 실제 코드를 시험 폴더에서 켜 두고, 핸드폰 시험(PcLoopTest)이 시키는 일을 한다. 한 줄에 하나씩 JSON으로 묻고 답한다.
//   ./gradlew :core:test --tests '*PcLoopTest*' -Pjasoseorab.pc=<PC판 저장소 폴더>
const fs = require('node:fs/promises');
const path = require('node:path');
const readline = require('node:readline');

const pc = path.resolve(process.argv[2]), root = path.join(path.resolve(process.argv[3]), 'Jasoseorab');
const { createProjectStore } = require(path.join(pc, 'project-store.js'));
const { createListStore } = require(path.join(pc, 'list-store.js'));
const { createPhoneNotes } = require(path.join(pc, 'phone-notes.js'));
const dirs = Object.fromEntries(['projects', 'history', 'backups', 'trash', 'files'].map(n => [n, path.join(root, n)]));

const work = {
  async write({ pid, qid, text }) {
    const p = await projectStore.readProject(pid);
    p.questions.find(q => q.id === qid).content = text;
    await projectStore.updateProject(pid, p);
  },
  async role({ pid, text }) {
    const p = await projectStore.readProject(pid);
    await projectStore.updateProject(pid, { ...p, role: text });
  },
  async material({ id, notes }) {
    const { list, version } = await lists.readListState('materials');
    await lists.saveList('materials', { base: version, list: list.map(m => m.id === id ? { ...m, notes, notesRich: null } : m) });
  },
  take: async () => phone.apply(await phone.read('folder-1')),
  async choose({ use }) {
    for (let ask; (ask = (await phone.state()).asks[0]);) {
      await phone.choose({ id: ask.id, field: ask.field, use: ask.reason === 'gone' || ask.locked ? 'now' : use, seen: ask.now });
    }
  },
  state: async () => { const s = await phone.state(); return { asks: s.asks.length, unread: s.unread }; },
};
let projectStore, lists, phone;
(async () => {
  for (const dir of Object.values(dirs)) await fs.mkdir(dir, { recursive: true });
  projectStore = createProjectStore({ dirs, log() {} });
  lists = createListStore({ root, dirs });
  phone = createPhoneNotes({ root, dirs, projectStore, lists, log() {} });
  for await (const line of readline.createInterface({ input: process.stdin })) {
    const ask = JSON.parse(line);
    try { console.log(JSON.stringify({ ok: await work[ask.do](ask) ?? true })); }
    catch (e) { console.log(JSON.stringify({ error: e.stack })); }
  }
})();
