# Hannun WebView for Android

한눈 서비스가 공통으로 사용하는 **독립 Android library**입니다. 앱 전체 프로젝트를 복제하지 않고, 두 앱이 이 소스 모듈의 고정된 Git commit을 submodule로 참조합니다. 앱별 HTML, 패키지, 광고 ID, 서명은 소비 앱에 있습니다.

## 제공 기능

| 영역 | 구현 |
|---|---|
| HTML 실행 | WebViewAssetLoader, `https://appassets.androidplatform.net/assets/index.html` |
| 네이티브 메시지 | WebViewCompat.addWebMessageListener, HTTPS origin + main frame + 현재 document 검사 |
| 백업 저장 | ACTION_CREATE_DOCUMENT, JSON/text MIME, 안전한 basename, UTF-8 최대 5 MiB |
| 백업 불러오기 | ACTION_OPEN_DOCUMENT, content URI만 전달, 알려진 크기 5 MiB 제한 |
| 인쇄 | Android PrintManager + WebView PrintDocumentAdapter, 인쇄창 종료 callback |
| 공유 | 앱의 공개 HTTPS 경로로 제한한 ACTION_SEND |
| 외부 링크 | HTTPS Custom Tabs, 실패 시 HTTPS ACTION_VIEW |
| 네트워크 | WebView에서 로컬 assets 외 요청 차단, SSL 오류 취소 |
| 광고 공존 | AdMobNative/1 UA, AdFit 요청과 빈 컨테이너 제거 |
| 생명주기 | WebView pause/resume/destroy, SAF 취소, 시스템·키보드 inset 처리 |

AdMob과 Play 업데이트는 이 라이브러리에 복제하지 않습니다. 앱에서 각각 기존 공통 AAR을 의존하고 제공된 hooks에 연결합니다. 공통계정은 외부 브라우저에서 열리며 로컬 기록과 자동 동기화하지 않습니다.

## 소비 앱 연결

```kotlin
// App settings.gradle.kts
include(":hannun-webview")
project(":hannun-webview").projectDir =
    file("libraries/hannun-webview-android/library")

// App app/build.gradle.kts
implementation(project(":hannun-webview"))
implementation("com.github.softm:hannun-admob-android:1.0.4")
implementation("com.github.softm:hannun-in-app-update-android:1.0.0")
```

Activity는 `HannunWebViewActivity`를 상속하고 `webConfig()`에서 앱 이름/공개 URL/Debug 여부를 제공합니다. `onWebViewCreated(WebView, LinearLayout)`에서 공통 광고·업데이트 manager를 생성합니다. 업데이트/개인정보/종료 메뉴는 각각의 protected hook으로 전달됩니다.

## 웹 메시지 계약

```javascript
HannunNative.postMessage(JSON.stringify({
  type: "downloadText",
  name: "백업.json",
  mime: "application/json",
  text: JSON.stringify(backup)
}));
HannunNative.postMessage(JSON.stringify({ type: "print" }));
HannunNative.postMessage(JSON.stringify({
  type: "share", title: "서비스", text: "소개", url: "https://example.com/app/"
}));
HannunNative.onmessage = function (event) {
  const result = JSON.parse(event.data);
  // downloadResult: ok, cancelled, message
  // printResult: 인쇄 화면이 닫혔다는 알림. 실제 프린터 출력 성공 보장이 아님.
};
```

원시 메시지는 12 MiB 문자 수 이내, 실제 파일 본문은 UTF-8 5 MiB 이내입니다. JSON escape의 증가를 고려해 한도를 분리합니다. 파일 본문은 그대로 보존하므로 손상된 백업의 원본 복구도 가능합니다. 메시지 bridge를 지원하지 않는 오래된 Android System WebView에서는 네이티브 내보내기 기능 사용을 위해 WebView 업데이트가 필요합니다.

## 빌드와 검증

```sh
./gradlew :library:testDebugUnitTest :library:assembleDebug
```

- JDK 17, Android SDK 36, AGP 8.13.2, Gradle 8.13.
- 실제 Gradle 8.13 wrapper JAR과 배포 ZIP checksum을 고정했습니다.
- 단위 테스트는 origin 우회, 경로 이탈, MIME/파일명, Unicode UTF-8 용량, AdFit 구분, 공유 경로를 검증합니다.
- 파일 선택/저장, 인쇄창, 외부 브라우저, UMP 광고, Google Play 업데이트는 실제 Android 기기에서 확인해야 합니다.
- SAF 파일 선택 중 프로세스가 종료되면 미완료 저장을 다시 시작해야 합니다. 일반 회전은 소비 앱의 configChanges로 Activity를 유지합니다.

## 근거

- [AGP 8.13.2 호환성](https://developer.android.com/build/releases/agp-8-13-0-release-notes?hl=en)
- [WebViewCompat 메시지 API](https://developer.android.com/reference/androidx/webkit/WebViewCompat#addWebMessageListener(android.webkit.WebView,java.lang.String,java.util.Set,androidx.webkit.WebViewCompat.WebMessageListener))
- [WebViewAssetLoader](https://developer.android.com/reference/androidx/webkit/WebViewAssetLoader)
- [Gradle 공식 checksum](https://gradle.org/release-checksums/)
- Wrapper source: [gradle/gradle v8.13.0](https://github.com/gradle/gradle/tree/v8.13.0/gradle/wrapper)

## 지도 보고서 PDF 저장 및 공유 (선택형)

새 Activity에서는 STARTED 이전에 `HannunReportShare reportShare = new HannunReportShare(this, "https://huyanghannun.softm.net");`를 등록하고, 자체 지도 WebView에서 최초 load 전에 `reportShare.attach(webView)`를 호출합니다. Activity 종료 시 `reportShare.close()`를 호출합니다. 기존 로컬 HTML Activity 및 기존 광고/업데이트 기능은 변경하지 않습니다.

웹은 `HannunReportNative.postMessage(JSON.stringify({type:"saveAndSharePdf",name,base64}))`를 명시적 버튼에서 호출합니다. main-frame 및 정확한 HTTPS origin, 최대 10 MiB PDF 헤더/파일명 검사 후 SAF 사용자 저장 위치에 기록합니다. 파일 저장 성공 후 KakaoTalk 공유 화면을 열며, 미설치 등 실패 시 일반 공유 선택창을 엽니다. 수신자 선택/전송은 사용자 작업입니다. 저장 및 공유 요청 결과는 bridge의 onmessage로 반환합니다. 소비 앱에 명시적 통합 및 실기기 검증 필요.

## HTTPS 지도 서비스 호스트 (선택형)

`HannunRemoteMapActivity`는 기존 로컬 asset host와 독립적입니다. `mapUrl()`에 서비스 HTTPS URL을 지정하고 manifest에 인터넷/위치 권한을 선언합니다. 정확한 origin의 main frame에만 PDF bridge를 붙이며 HTTPS 외부 링크는 외부 브라우저, 전화 링크는 전화 앱, SSL 오류는 취소합니다. SAF 저장 및 KakaoTalk 공유는 HannunReportShare를 재사용합니다. `onMapWebViewCreated(view, adHost)`에서 공통 광고·업데이트·리뷰를 의존하고 생명주기를 연결합니다. `onCreateNativeControls`는 앱별 개인정보·업데이트 메뉴를 위한 선택형 슬롯입니다. Android 24 이상, WebView 최신 버전 권장. OAuth 외부 브라우저 앱 복귀 및 파일 다운로드의 실기기 검증은 소비 서비스에서 수행합니다.

### Public collection link sharing (opt-in)
Override `collectionShareSiteId()` in a remote map activity to enable `HannunTextShare`. The WebMessage listener accepts only the current main-frame exact HTTPS origin and bounded hns public IDs for that site/path; no account credentials or arbitrary links. It opens Android's ACTION_SEND chooser (KakaoTalk if installed), never sends automatically. Older host/WebView falls back to Web Share/clipboard. Existing hosts remain disabled by default.

## 1.1.0 원격 지도 링크
HannunRemoteMapActivity는 자동 적용됩니다. 자체 Activity는 Activity 컨텍스트로 생성한 WebView에 HannunMapLinks(homeUrl)를 인스턴스별로 연결합니다. setSupportMultipleWindows(true), 자동 팝업 금지, shouldOverrideUrlLoading → override, onCreateWindow → popup, onPageStarted → trusted 검사, 상태 저장·복원 → save/restore, onDestroy → close 순으로 연결합니다. 복원 실패 시 서비스 시작 URL만 로드합니다. 구버전 방문 기록은 재사용하지 않습니다. OAuth 콜백은 기존 앱이 담당합니다.

사용자 제스처가 있는 새 창은 임시 WebView에서 첫 목적지만 처리합니다. 카카오 link/to와 네이버 p/search는 앱 우선, 실패 시 원본 HTTPS를 엽니다. 직접 호출한 지도 스킴은 목적지 좌표 또는 검색어로 웹 대체하며 지원하지 않는 형식은 지도 홈으로 연결될 수 있습니다. 일반 HTTP는 차단합니다. 기존 로컬 자산 호스트에는 적용하지 않습니다.

검증 명령은 bash gradlew :library:testDebugUnitTest :library:assembleRelease 입니다. 소비 앱은 릴리스 커밋을 고정하고 이전 버전으로 돌아갈 때 호출부와 의존성을 함께 되돌립니다.
