'use strict';

// PC판의 실제 코드로 시험 자료를 만든다. 내용은 모두 지어낸 것이다.
//   node dev/pc-fixture.js <PC판 저장소 폴더>
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');

const pc = path.resolve(process.argv[2] || '../Jasoseorab');
const { createProjectStore } = require(path.join(pc, 'project-store.js'));
const { createListStore } = require(path.join(pc, 'list-store.js'));
const { createBackup } = require(path.join(pc, 'backup.js'));
const { byteLen, parseQuestions, parseLimit } = require(path.join(pc, 'public/writing.js'));
const out = path.resolve(__dirname, '../core/src/test/resources/pc');

const texts = ['', '가나다 abc', '첫 줄\n둘째 줄\r\n셋째 줄\r넷째', '빵 굽는 고양이 🐈 café', '\u3000전각\u00a0공백\u200b', '漢字와 ½, “따옴표”…'];
const charsNoSpace = s => [...s.replace(/\r\n?/g, '\n').replace(/\s/g, '')].length;
const measure = texts.map(text => ({
  text, chars: [...text.replace(/\r\n?/g, '\n')].length, charsNoSpace: charsNoSpace(text),
  utf8: byteLen(text, 'utf8', 1), utf8nl2: byteLen(text, 'utf8', 2), euckr: byteLen(text, 'euckr', 1), euckrnl2: byteLen(text, 'euckr', 2),
}));

const pastes = [
  '1. 지원 동기를 써 주세요. (700자 이내, 공백 포함)\n2) 성장 과정\n최대 1,000byte\n문항 3 입사 후 포부 [300~500자]',
  '① 빵을 좋아하는 이유\n한글 1자 = 3바이트, 1500바이트 이내\n② 가장 많이 태운 빵\n공백 제외 600자 미만',
  '우리 가게를 고른 이유\n(최소 200자 최대 800자)\n가장 자신 있는 일',
  'Q1.\n자기소개\n500자 이상', '3번 지원자격 확인\n3자리 숫자', '',
];
const base = { unit: 'bytes', min: 0, max: 1000, enc: 'utf8', nl: 1 };
const questions = pastes.map(text => ({ text, questions: parseQuestions(text).map(q => ({ ...q, limit: parseLimit(q.title + '\n' + q.prompt, base) })) }));

async function main() {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), 'jasoseorab-fixture-'));
  try {
    const dirs = Object.fromEntries(['projects', 'history', 'backups', 'files', 'trash'].map(n => [n, path.join(root, n)]));
    for (const d of Object.values(dirs)) await fs.mkdir(d, { recursive: true });
    const projects = createProjectStore({ dirs, log: console.warn });
    const lists = createListStore({ root, dirs });
    const limit = { unit: 'chars', min: 0, max: 700, enc: 'utf8', nl: 1 };
    let p = await projects.createProject({
      name: '달빛제과', role: '신메뉴 기획', deadline: '2027-01-15T18:00', url: 'https://example.com/apply', memo: '면접은 2월', memoRich: null,
      status: 'writing', pinned: false, defaultLimit: limit,
      questions: [
        { title: '지원 동기', prompt: '지원한 이유를 써 주세요.', content: '달을 닮은 빵을 만들고 싶습니다.', memo: '', status: 'draft', hasWritten: true, materialIds: [], limit,
          comments: [{ id: 'c1', start: 0, quote: '달을 닮은 빵', text: '좋아요', t: 1 }] },
        { title: '성장 과정', prompt: '', content: '', memo: '', status: 'draft', hasWritten: false, materialIds: [], comments: [], limit },
      ],
    });
    p.questions[0].content += '\n"둥근" 것은 모두 좋아합니다. 🌕';
    p = await projects.updateProject(p.id, p);
    await projects.recordHistory(p.id, p.questions[0].id, { type: 'manual', label: '중간 저장', content: p.questions[0].content });
    await lists.saveList('materials', { base: '', list: [
      { id: 'mat000000001', title: '', period: '', role: '', tags: ['끈기'], situation: '', action: '', result: '', lesson: '', notes: '식빵 백 번 굽기\n아흔아홉 번 태웠다.', createdAt: 1, updatedAt: 1 },
      { id: 'mat000000002', title: '동아리 축제', period: '2024', role: '총무', tags: [], situation: '예산이 부족했다.', action: '', result: '', lesson: '', notes: '', createdAt: 1, updatedAt: 1 },
    ] });
    await lists.saveList('specs', { base: '', list: [
      { id: 'spec00000001', kind: 'lang', name: '고양이어 능력시험', language: '고양이어', score: '3급', issuer: '', number: '', date: '2026-05-01', expires: '', notes: '', noExpiry: true, createdAt: 1, updatedAt: 1 },
    ] });
    const backup = await createBackup(root);
    await fs.mkdir(out, { recursive: true });
    await fs.copyFile(backup.path, path.join(out, 'backup.zip'));
    await backup.dispose();
    await fs.copyFile(path.join(dirs.projects, p.id + '.json'), path.join(out, 'project.json'));
    await fs.writeFile(path.join(out, 'questions.json'), JSON.stringify(questions, null, 1));
    await fs.writeFile(path.join(out, 'measure.json'), JSON.stringify(measure, null, 1));
  } finally { await fs.rm(root, { recursive: true, force: true }); }
}
main().catch(e => { console.error(e); process.exitCode = 1; });
