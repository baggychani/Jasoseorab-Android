'use strict';

// PC판의 실제 코드를 시험 폴더에서 켜 두고, 핸드폰 시험(PcLoopTest)이 시키는 일을 한다. 한 줄에 하나씩 JSON으로 묻고 답한다.
//   ./gradlew :core:test --tests '*PcLoopTest*' -Pjasoseorab.pc=<PC판 저장소 폴더>
const fs = require('node:fs/promises');
const path = require('node:path');
const readline = require('node:readline');

const pc = path.resolve(process.argv[2]), root = path.join(path.resolve(process.argv[3]), 'Jasoseorab');
const { createProjectStore } = require(path.join(pc, 'project-store.js'));
const { createListStore } = require(path.join(pc, 'list-store.js'));
const { createTrashStore } = require(path.join(pc, 'trash-store.js'));
const { createPhoneNotes } = require(path.join(pc, 'phone-notes.js'));
const dirs = Object.fromEntries(['projects', 'history', 'backups', 'trash', 'files'].map(n => [n, path.join(root, n)]));

const work = {
  // 지원서와 기록은 화면에서와 같은 저장소를 통한다. 시험 폴더만 쓴다.
  create: ({ project }) => projectStore.createProject(project),
  async place({ pid, archivedAt, pinned }) {
    const p = await projectStore.readProject(pid);
    if (archivedAt !== undefined) p.archivedAt = archivedAt;
    if (pinned !== undefined) p.pinned = pinned;
    return projectStore.updateProject(pid, p);
  },
  record: ({ pid, qid, content, name }) => projectStore.recordHistory(pid, qid, { type: 'manual', content, label: name }),
  mark: ({ pid, qid, id, name, starred }) => projectStore.editHistory(pid, qid, id, { name, starred }),
  async inspect({ pid, qid }) {
    return {
      project: await projectStore.readProject(pid),
      trashed: (await trash.listTrash()).projects.some(p => p.id === pid),
      history: await projectStore.listHistory(pid, qid),
      records: (await projectStore.readHistory(pid, qid)).map(h => h.content),
    };
  },
  async write({ pid, qid, text }) {
    const p = await projectStore.readProject(pid), q = p?.questions.find(q => q.id === qid);
    if (!q) return;
    q.content = text;
    await projectStore.updateProject(pid, p);
  },
  async role({ pid, text }) {
    const p = await projectStore.readProject(pid);
    if (p) await projectStore.updateProject(pid, { ...p, role: text });
  },
  async material({ id, notes }) {
    const { list, version } = await lists.readListState('materials');
    await lists.saveList('materials', { base: version, list: list.map(m => m.id === id ? { ...m, notes, notesRich: null } : m) });
  },
  // 휴지통에 넣고 꺼내기. 화면에서 하는 것과 같이 핸드폰에도 알린다.
  async bin({ id }) {
    if (await projectStore.readProject(id)) return projectStore.deleteProject(id);
    const { projects: [x] } = await trash.listTrash();
    if (!x) return;
    await trash.restoreItem('project', x.key);
    await phone.returned('project', x.id);
  },
  async binMaterial({ id }) {
    const { list, version } = await lists.readListState('materials');
    if (list.some(m => m.id === id)) return lists.saveList('materials', { base: version, list: list.filter(m => m.id !== id) });
    const x = (await trash.listTrash()).materials.find(x => x.material.id === id);
    if (!x) return;
    await trash.restoreItem('material', x.key);
    await phone.returned('material', id);
  },
  async drop({ pid, qid }) {
    const p = await projectStore.readProject(pid);
    if (p.questions.length > 1) await projectStore.updateProject(pid, { ...p, questions: p.questions.filter(q => q.id !== qid) });
  },
  take: async () => phone.apply(await phone.read('folder-1')),
  async choose({ use }) {
    for (let ask; (ask = (await phone.state()).asks[0]);) {
      await phone.choose({ id: ask.id, field: ask.field, use: ask.reason === 'gone' || ask.locked ? 'now' : use, seen: ask.now });
    }
  },
  state: async () => { const s = await phone.state(); return { asks: s.asks.length, unread: s.unread }; },
};
let projectStore, lists, trash, phone;
(async () => {
  for (const dir of Object.values(dirs)) await fs.mkdir(dir, { recursive: true });
  projectStore = createProjectStore({ dirs, log() {} });
  lists = createListStore({ root, dirs });
  trash = createTrashStore({ root, dirs, projectStore, lists, filesDir: id => path.join(dirs.files, id), listFiles: async () => [], log() {} });
  phone = createPhoneNotes({ root, dirs, projectStore, lists, trash, log() {} });
  for await (const line of readline.createInterface({ input: process.stdin })) {
    const ask = JSON.parse(line);
    try { console.log(JSON.stringify({ ok: await work[ask.do](ask) ?? true })); }
    catch (e) { console.log(JSON.stringify({ error: e.stack })); }
  }
})();
