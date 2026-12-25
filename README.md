# 자소서랍 안드로이드

[자소서랍](https://github.com/baggychani/Jasoseorab) PC판의 핸드폰 앱이다. 서랍을 당겨 지원서와 소재, 자격·스펙을 꺼내 보고, 그 자리에서 새로 쓰고 고친다. Kotlin과 Jetpack Compose로 만들었다.

## 폰에서 켜 보기

**APK로 설치하기**

1. 받은 `자소서랍-버전.apk`를 폰에서 누른다.
2. ‘출처를 알 수 없는 앱’ 안내가 나오면 그 앱(내 파일, 드라이브 등)에 설치를 허용한다.
3. 새 APK를 그 위에 설치하면 쓰던 글이 그대로 남는다. 앱을 삭제하면 글도 지워지므로, 먼저 앱의 ‘가져오기와 백업’에서 백업 파일을 만든다.

**Android Studio로 실행하기**

1. File › New › Project from Version Control에서 `https://github.com/baggychani/Jasoseorab-Android.git`을 연다.
2. 아래쪽 진행 표시가 끝날 때까지 기다린다. 처음에는 필요한 도구를 받느라 몇 분 걸린다.
3. 위쪽에서 기기를 고르고 초록색 ▶를 누른다. 폰을 쓰려면 개발자 옵션의 USB 디버깅을 켜고 케이블로 연결한다. 폰이 없으면 Device Manager에서 가상 폰을 만든다.

Android Studio로 설치한 앱은 ‘자소서랍 개발판’이고 아이콘 바탕이 짙은 남색이다. 평소 쓰는 앱과 글을 따로 저장하므로 마음껏 시험해도 된다.

## PC판과 글 옮기기

아직 자동으로 동기화하지 않는다. 앱에는 인터넷 권한이 없고, 글은 폰 안에만 있다.

- **PC → 폰**: PC판의 ‘백업’에서 전체 백업 ZIP을 만들어 폰으로 보내고, 앱의 지원서 서랍 › ‘가져오기와 백업’에서 고른다. 문항 단위로 합치며 폰에서 고친 글은 덮어쓰지 않는다. 양쪽에서 고친 답변은 폰의 글을 두고 PC의 글을 ‘지난 글’에 넣는다.
- **폰 → PC**: 지원서 맨 아래의 ‘PC로 보낼 파일 만들기’로 `.jasoseo` 파일을 보내 PC판에서 새 지원서로 가져온다.

## 글을 지키는 방법

- 쓰는 대로 0.4초 뒤에 저장하고, 다른 앱으로 넘어가는 순간 남은 글까지 저장한다.
- 파일은 옆에 다 쓴 뒤 한 번에 바꿔 끼운다. 저장하다 꺼져도 앞의 글이 남는다.
- 3분마다, 많이 지우기 직전, 문항을 빼기 직전에 ‘지난 글’을 남긴다. 날짜별 사본도 따로 둔다.
- 버린 것은 직접 지울 때까지 휴지통에 있다.
- 폰의 구글 백업이 켜져 있으면 새 폰으로 옮길 때 글도 함께 옮겨진다.

## 폴더

| 폴더 | 내용 |
|---|---|
| `core` | 글을 저장하고 합치는 규칙. 안드로이드와 상관없는 순수 코틀린이다. 파일 모양은 PC판의 `data` 폴더와 같다. |
| `app` | 화면. `ui/Cabinet.kt`가 서랍의 움직임, `ui/Pages.kt`가 종이 뽑기, `ui/Drawers.kt`가 서랍 속, `ui/AppPages.kt`와 `ui/CardPages.kt`가 쓰는 화면이다. `Desk.kt`가 화면과 저장소를 잇는다. |
| `dev` | PC판의 실제 코드로 형식을 맞춰 보는 도구 |

## 시험

```
./gradlew :core:test :app:testDebugUnitTest
```

화면 시험은 폰 없이 앱을 켜서 눌러 보고 `app/build/screens`에 사진을 남긴다. PC판의 저장 형식이 바뀌면 `node dev/pc-fixture.js <PC판 폴더>`로 시험 자료를 다시 만들고, `node dev/pc-check.js <PC판 폴더>`로 폰이 쓴 파일을 PC판이 읽는지 본다. 시험 자료는 모두 지어낸 글이다.

## 설치용 APK

```
./gradlew :app:assembleRelease -Pjasoseorab.signing=<signing.properties가 있는 곳>
```

서명 열쇠는 저장소에 올리지 않는다. 열쇠가 바뀌면 쓰던 앱 위에 설치할 수 없으므로 잃어버리지 않게 따로 보관한다.

## 글꼴

히조이체와 Pretendard는 SIL Open Font License 1.1을 따른다. 전문은 `app/src/main/assets/licenses`에 있다.
