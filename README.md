<img src="docs/icon.png" width="112" alt="">

# 자소서랍 안드로이드

[자소서랍](https://github.com/baggychani/Jasoseorab) PC판의 핸드폰 앱이다. 서랍을 당겨 지원서와 소재, 자격·스펙을 꺼내 보고, 그 자리에서 새로 쓰고 고친다. Kotlin과 Jetpack Compose로 만들었다.

## 핸드폰에서 켜 보기

**APK로 설치하기**

1. [릴리스](https://github.com/baggychani/Jasoseorab-Android/releases/latest)에서 `Jasoseorab-버전.apk`를 받아 핸드폰에서 누른다.
2. ‘출처를 알 수 없는 앱’ 안내가 나오면 그 앱(내 파일, 드라이브 등)에 설치를 허용한다.
3. 0.2.0부터는 새 버전이 나오면 앱이 알려 준다. ‘지금 업데이트’를 누르면 받아서 설치 화면까지 열어 주고, 쓰던 글은 그대로 남는다. 앱을 삭제하면 글도 지워지므로, 먼저 지원서 서랍 맨 아래의 ‘백업’에서 백업 파일을 만든다.

**Android Studio로 실행하기**

1. File › New › Project from Version Control에서 `https://github.com/baggychani/Jasoseorab-Android.git`을 연다.
2. 아래쪽 진행 표시가 끝날 때까지 기다린다. 처음에는 필요한 도구를 받느라 몇 분 걸린다.
3. 위쪽에서 기기를 고르고 초록색 ▶를 누른다. 핸드폰을 쓰려면 개발자 옵션의 USB 디버깅을 켜고 케이블로 연결한다. 핸드폰이 없으면 Device Manager에서 가상 핸드폰을 만든다.

Android Studio로 설치한 앱은 ‘자소서랍 개발판’이고 아이콘 바탕이 짙은 남색이다. 평소 쓰는 앱과 글을 따로 저장하므로 마음껏 시험해도 된다.

## PC판과 글 맞추기

첫 화면의 PC 그림을 눌러 구글 계정을 고르면 구글 드라이브로 PC판과 글을 맞춘다. 앱을 열 때, 종이를 덮을 때, 켜 둔 동안 2분마다 맞춘다. 앱을 닫은 뒤에는 인터넷이 닿을 때 고친 글을 이어서 올린다.

- 핸드폰은 PC의 `Jasoseorab` 폴더를 읽기만 하고(`drive.readonly`), 고친 글은 옆의 `Jasoseorab-Phone` 폴더에 매번 새 파일로 올린다(`drive.file`). 있는 파일을 고치거나 지우는 요청은 앱에 없다. PC판이 그 파일을 읽어 원본에 넣는다.
- 올리는 파일에는 고치기 전에 본 글(`base`)과 고친 글(`next`)이 함께 들어 있다. PC의 글이 `base`와 다르면 PC판은 본문을 바꾸지 않고 두 글을 보여 주며 고르게 한다. 고를 때까지 핸드폰에는 핸드폰의 글이 보인다.
- 폴더를 끝까지 다 읽었을 때만 넣는다. 도중에 끊기거나 파일이 겹쳐 있으면 아무것도 바꾸지 않는다. 글을 고치는 종이가 펼쳐져 있는 동안에도 넣지 않는다.
- PC에서 버린 지원서는 PC의 휴지통에 있는 것이 확인될 때만 핸드폰의 휴지통으로 옮긴다. 핸드폰에서 버린 것은 PC(1.5.1부터)에서도 휴지통으로 간다. PC에서 그 뒤에 고친 글이면 버리지 않고 핸드폰에 도로 가져온다.
- 양쪽에서 다르게 고친 칸은 PC 그림을 누르면 나오는 ‘고를 글’에서 두 글을 보고 고른다. 고르지 않은 글도 지난 글이나 휴지통에 남는다.
- PC에서 소재와 스펙에 넣은 사진과 파일은 볼 때만 받아 핸드폰 임시 폴더에 둔다. 핸드폰에서는 보기만 한다.
- 핸드폰에서 고친 글이 PC에 나타나려면 PC판이 1.5.0 이상이어야 한다.

규칙은 `core`의 `Notes.kt`, `Merge.kt`, `Drive.kt`에, 로그인과 맞추는 때는 `app`의 `Google.kt`, `PcLink.kt`에 있다. 구글 클라우드에는 패키지 이름과 서명의 SHA-1만 등록하면 되고, 앱에 넣는 비밀값은 없다. ‘자소서랍 개발판’은 패키지 이름이 달라 따로 등록해야 이을 수 있다.

## 글을 지키는 방법

- 손을 멈추면 0.4초 뒤에, 쉬지 않고 쓰면 1초마다 저장하고, 다른 앱으로 넘어가는 순간 남은 글까지 저장한다.
- 파일은 옆에 다 쓴 뒤 한 번에 바꿔 끼운다. 저장하다 꺼져도 앞의 글이 남는다.
- 3분마다, 많이 지우기 직전, 문항을 빼기 직전에 ‘지난 글’을 남긴다. 날짜별 사본도 따로 둔다.
- 버린 것은 직접 지울 때까지 휴지통에 있다.
- 마감 알림은 ‘작성 중’인 지원서만 3일 전, 하루 전, 당일 아침 9시(오전 마감이면 당일 7시)에 띄운다. 핸드폰에 있는 마감을 보므로, PC에서 바꾼 마감은 앱을 한 번 열어야 반영된다.
- 핸드폰의 구글 백업이 켜져 있으면 새 핸드폰으로 옮길 때 글도 함께 옮겨진다.

## 폴더

| 폴더 | 내용 |
|---|---|
| `core` | 글을 저장하고 합치는 규칙. 안드로이드와 상관없는 순수 코틀린이다. 파일 모양은 PC판의 `data` 폴더와 같다. |
| `app` | 화면. `ui/Cabinet.kt`가 서랍의 움직임, `ui/Pages.kt`가 종이 뽑기, `ui/Drawers.kt`가 서랍 속, `ui/AppPages.kt`와 `ui/CardPages.kt`가 쓰는 화면이다. `ui/DrivePage.kt`가 PC와 잇는 화면, `ui/UpdatePage.kt`가 새 버전을 알리는 화면이다. 글을 쓰고 고치는 종이(`Page.edits`)는 화면을 가득 채운다. `Desk.kt`가 화면과 저장소를 잇는다. |
| `dev` | PC판의 실제 코드로 형식을 맞춰 보는 도구 |

## 시험

```
./gradlew :core:test :app:testDebugUnitTest
```

화면 시험은 핸드폰 없이 앱을 켜서 눌러 보고 `app/build/screens`에 사진을 남긴다. PC판의 저장 형식이 바뀌면 `node dev/pc-fixture.js <PC판 폴더>`로 시험 자료를 다시 만들고, `node dev/pc-check.js <PC판 폴더>`로 핸드폰이 쓴 파일을 PC판이 읽는지 본다. `./gradlew :core:test --tests '*PcLoopTest*' -Pjasoseorab.pc=<PC판 폴더>`는 핸드폰 앱과 PC판의 실제 코드를 이어 놓고, 가짜 드라이브(`core/src/fake`)가 파일을 뒤섞어 늦게 옮겨도 고친 글이 사라지지 않고 같아지는지 본다. `core/build/notes-sample`에는 핸드폰이 올린 파일과 PC가 합친 뒤의 모습이 남는다. 시험 자료는 모두 지어낸 글이다.

## 설치용 APK

```
./gradlew :app:assembleRelease -Pjasoseorab.signing=<signing.properties가 있는 곳>
```

서명 열쇠는 저장소에 올리지 않는다. 열쇠가 바뀌면 쓰던 앱 위에 설치할 수 없으므로 잃어버리지 않게 따로 보관한다.

## 새 버전 내기

1. `app/build.gradle.kts`의 `versionCode`와 `versionName`을 올리고, `app/src/main/res/raw/changes.json`의 맨 위에 바뀐 점을 쓴다.
2. PR을 올리면 GitHub가 시험하고, 한 번 쓰고 버리는 열쇠로 APK를 만들어 가상 핸드폰에 덮어 설치해 본다. 이때는 게시하지 않는다.
3. `main`에 합치면 같은 일을 정식 열쇠로 다시 하고, 모두 통과하면 릴리스에 `Jasoseorab-버전.apk`와 `update.json`을 게시한다. 하나라도 실패하면 게시하지 않는다. 버전이 그대로면 아무 일도 하지 않는다.

`main`에 새 버전을 합치는 것이 곧 배포다. 규칙은 `.github/workflows/release.yml`에 있다.

**서명 열쇠 넣기 (처음 한 번)**

[새 비밀값](https://github.com/baggychani/Jasoseorab-Android/settings/secrets/actions/new) 화면의 Name에 `ANDROID_SIGNING`, Secret에 `signing.properties`와 열쇠 파일을 묶은 글자를 넣는다. 글자는 두 파일이 있는 폴더에서 `tar -cz signing.properties <열쇠 파일> | base64 -w0`으로 만든다. 비밀값은 넣은 뒤에 아무도 다시 볼 수 없고, 다른 사람이 보낸 PR에도 전해지지 않는다. 이 값이 없으면 `main`에 합쳐도 게시하지 않는다. 합친 뒤에 넣었으면 Actions의 ‘새 버전 게시’에서 Re-run all jobs를 누른다.

앱은 켤 때와 켜 두는 동안 1시간마다 최신 릴리스의 `update.json`을 읽는다. 새 버전이면 첫 화면에서 알려 주고, 글을 쓰는 중에는 끼어들지 않는다. 받은 파일은 크기와 SHA-256, 패키지 이름과 서명을 확인한 뒤에만 설치 화면으로 넘기고, 다르면 지우고 이유를 보여 준다. 한 번 올린 버전의 파일은 바꾸지 않는다. 잘못 나갔으면 고쳐서 더 높은 버전으로 다시 올린다. 안드로이드는 낮은 버전으로 되돌려 설치하지 못한다.

이 저장소와 릴리스는 공개되어 있어 누구나 받을 수 있다. 앱에는 비밀값도, 누구의 글도 들어 있지 않다.

## 글꼴

제목과 버튼에는 [오뮤 다예쁨체](https://noonnu.cc/font_page/1136)를, 본문에는 Pretendard를 쓴다. 안드로이드 10부터는 오뮤 다예쁨체에 없는 기호를 히조이체에서 먼저 찾는다. 글꼴 정보는 [글꼴 안내](app/src/main/assets/licenses/LICENSE.md)에 있다.
