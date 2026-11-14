# Knowledge Tree connection

Notion에 흩어진 컴퓨터 공부 메모를 **과목 → 대단원 → 개념**으로 정리하고, 개념을 누르면 그 내용을 공부한 원문으로 돌아가는 Codex 플러그인이다. 그림은 Excalidraw를 참고해 만든 별도 웹앱 **genieDraw**에 저장한다. 예를 들어 네트워크를 복습할 때는 `네트워크와 통신 → 신뢰성 있는 전달 → TCP 재전송` 가지를 따라간다. 그림의 ‘복구 수단’ 화살표는 재전송이 TCP의 손실 복구에서 어떤 역할을 하는지 보여준다.

[Coding → Study 개념 목록](docs/coding-study-index.html)을 브라우저에서 열면 개념명이나 Notion 노트 제목으로 검색할 수 있다. 개념의 **대표 원문**은 해당 설명을 열고, **이 개념을 다룬 노트**는 같은 개념을 정리한 다른 Study 노트를 보여 준다. [genieDraw 그림](http://localhost:5174/drawing/cffceaeb-0fc1-4cdc-ac1c-19e0a55ef573)은 로컬 웹앱 실행 중에 열 수 있다.

저장소에 담은 `Coding → Study` 사례는 **노트 188편, 과목 11개, 대단원 35개, 개념 385개, 개념 사이의 관계 36개**다. GitHub에서는 전체 그림을 PNG로 볼 수 있고, 저장소를 내려받으면 HTML 색인을 로컬 브라우저에서 검색할 수 있다. [전체 그림 PNG](docs/knowledge-tree-overview.png) · [분류와 관계 데이터](data/taxonomy.json) · [노트별 개념 색인](data/coding-study-index.json)

## 메모를 읽고 무엇을 판단하는가

| 판단할 질문 | 적용한 기준 |
|---|---|
| 어디에서 다시 찾을 개념인가? | 메모에서 개념 후보와 근거 구절을 찾고, 사용자가 고른 개념을 기존 가지와 비교한다. 같은 대상과 원리를 설명하면 기존 ID를 재사용한다. 새 과목이나 대단원이 필요하면 분류 근거와 후보 경로를 보여주고, 사용자가 확정한 경로를 저장한다. |
| 두 개념을 선으로 이을 근거가 있는가? | 과목·단원 소속은 실선으로 표시한다. 개념 간 점선에는 관계의 방향, 이름, 근거 문장이 필요하다. 예를 들어 ‘TCP 재전송 → TCP의 손실 복구’에는 ‘복구 수단’이라는 이름이 붙는다. |
| 복습할 때 어디로 돌아갈까? | 실제로 개념을 설명한 Notion 본문을 확인한다. 설명을 시작하는 블록 주소를 확인하면 그 위치에, 페이지 주소까지 확인하면 페이지에 연결한다. 같은 링크를 다시 요청하면 기존 연결을 유지한다. |

두 스킬의 판단 순서와 예시는 다음 문서에서 확인할 수 있다. [분류 스킬](plugins/knowledge-tree-connection/skills/classify-study-note/SKILL.md) · [그리기 스킬](plugins/knowledge-tree-connection/skills/draw-knowledge-tree/SKILL.md) · [메모 한 건의 실습 예시](examples/01-study-note.md)

## StudyAgent 프로젝트

**프로젝트 기간 · 2026년 10월 31일 ~ 11월 14일 (2주)**

“이거 어디서 들어봤는데?” 짧은 기간에 공부한 기록이 Notion 노트 188편으로 늘면서, 익숙한 개념도 어느 노트에서 어떻게 배웠는지 다시 찾기 어려웠다. Figma 같은 캔버스에서 가지를 따라 전체 흐름을 보고, 한 개념을 누르면 내가 쓴 설명으로 돌아갈 수 있으면 좋겠다고 생각했다. 이를 **공부한 개념을 계층으로 분류하는 단계**와 **경로와 출처를 genieDraw 그림에 반영하는 단계**로 나눠 만들었다.

모델이 제안한 연결을 어디까지 믿을 수 있을까? Codex가 개념 ID와 근거 구절을 반환하면 Java가 ID를 실제 후보 목록과 대조하고 인용문이 원문에 있는지 확인한다. 개념이 문맥에 맞는지는 내가 경로와 출처를 보고 판단한다. ‘반영’을 입력하면 선택한 그림에 경로와 Notion 링크를 적용하고, 변경이 있으면 저장한 그림을 다시 열어 확인한다.

11월 14일 실험에서 합성 메모 7개는 Codex 직접 호출과 StudyAgent 모두 기대한 판단·ID와 일치했다. 같은 규칙 위반 응답 7개를 넣었을 때는 기존 Java 예제가 2개, 현재 에이전트가 7개를 막았다. 그림 편집에서는 385개 경로와 36개 관계를 한 번에 보내고 변경분을 Java에서 확인해, 같은 그림을 만드는 도구 요청·응답 본문을 **56,416 → 31,663토큰(43.9% 감소)**으로 줄였다. [분류 실험 원자료](docs/studyagent-classification-results.json)

아래 UML의 위쪽은 프로그램 간 연결 구조다. 아래쪽 A는 Codex가 MCP 서버를 시작해 웹앱의 응답을 확인하는 과정이고, B는 StudyAgent가 TCP 메모를 받아 StudyTree에 반영하는 과정이다. [그림 원본 보기](docs/studyagent-two-flows.png) · [프로젝트 소개 PDF](docs/studyagent-portfolio.pdf)

![StudyAgent의 연결 구조와 두 실행 흐름. Codex의 최초 연결 확인과 TCP 메모의 분류·검증·승인·저장을 보여 준다.](docs/studyagent-two-flows.png)

## Codex에서 그림까지 어떻게 연결되는가

```mermaid
sequenceDiagram
    participant U as 사용자
    participant C as Codex와 스킬
    participant N as Notion
    participant J as Java MCP 서버
    participant G as genieDraw 웹앱
    U->>C: 메모와 대상 그림 지정
    C->>N: 관련 노트의 설명과 링크 확인
    N-->>C: 본문과 출처
    C->>J: 표준 입력으로 tools/call 전송
    J->>G: HTTP로 그림 열기
    G-->>J: 현재 그림과 revision
    J->>J: 기존 ID와 비교해 필요한 요소 구성
    opt 변경 사항이 있을 때
        J->>G: 읽을 때 받은 revision과 함께 저장
        G-->>J: 저장 결과
    end
    J-->>C: 표준 출력으로 도구 실행 결과 반환
    C-->>U: 반영 결과와 그림 링크
```

Codex는 플러그인의 `mcp.json`을 읽어 Java 프로세스를 실행한다. 두 프로세스는 표준 입력·출력으로 MCP 메시지를 주고받는다. 웹앱 주소는 Java가 환경 변수 `GENIEDRAW_BASE_URL`에서 읽는다. 그래서 Codex가 `list_drawings`를 호출할 때 인자는 `{}`다. Java가 로컬 로그인 쿠키로 현재 사용자를 조회하고, 그 사용자로 웹앱의 `/api/cloud`에 `drawing:list`를 보낸다. [실행 설정](plugins/knowledge-tree-connection/mcp.json) · [HTTP 요청 코드](plugins/knowledge-tree-connection/mcp/geniedraw/GenieDrawTools.java)

| Java 서버에 등록한 도구 | 그림에서 수행하는 일 |
|---|---|
| `check_connection` · `list_drawings` · `open_drawing` | 웹앱의 HTTP 응답 상태 확인, 현재 사용자의 그림 목록 조회, ID로 그림 열기 |
| `add_concept` | 개념 ID로 노드를 찾아 추가하거나 Notion 링크를 반영 |
| `sync_concept_path` | 과목·대단원·개념 한 경로를 받아 기존 노드를 재사용하고 빠진 가지를 그림에 반영 |
| `add_concept_relation` | 두 개념 사이에 방향과 이름이 있는 화살표를 그리고 근거 구절과 선택적 출처를 저장 |
| `apply_knowledge_tree` | 전체 개념 경로·관계와 선택한 Notion 링크를 한 요청으로 반영. 변경이 있으면 Java에서 한 번 저장하고 다시 열어 확인한 뒤 변경 건수와 버전을 반환 |

편집 도구는 그림을 열 때 받은 버전(`revision`)으로 저장한다. 그사이 다른 편집이 먼저 저장되면 서버가 충돌을 알린다. [도구 등록과 저장 처리](plugins/knowledge-tree-connection/mcp/geniedraw/GenieDrawMcpServer.java) · [노드와 화살표 배치](plugins/knowledge-tree-connection/mcp/geniedraw/GenieDrawHierarchy.java) · [설계 문서](docs/architecture.md)

## genieDraw MCP 사용 여부에 따른 토큰 차이

2026년 11월 12일, 같은 Notion `Coding → Study`를 두 번 그림으로 만들었다. 두 번째는 Notion 접근만 허용하고 genieDraw MCP 없이 로컬 웹앱의 HTTP API로 저장했다. **두 실행의 총량을 빼서 MCP의 절감량으로 볼 수는 없다.** 첫 작업에는 범위 탐색과 보조 에이전트가 포함됐고, 두 번째는 처음부터 범위를 지정하고 원문을 발췌해 한 번에 분류했다.

| 실행과 측정 범위 | 입력(캐시 포함) | 그중 캐시 입력 | 출력 | 합계 |
|---|---:|---:|---:|---:|
| MCP 사용: 첫 작업 전체 | 15,515,114 | 15,181,696 | 44,949 | 15,560,063 |
| MCP 미사용: 새 그림에 실제로 쓴 개념·관계 분류 1회 | 96,637 | 0 | 4,631 | 101,268 |
| MCP 미사용: 캐시 입력이 있어 결과를 버린 첫 분류 시도 | 96,568 | 5,120 | 4,600 | 101,168 |

두 번째 작업의 **저장·재조회 직후 중간 집계**는 6,724,255토큰이다. “Notion 접근까지는 허용”한 요청부터 12:12:19 KST까지의 메인 대화 6,521,819토큰과 위 별도 분류 두 번(202,436토큰)의 합이다. 메인 대화에는 Notion 조회·준비·검증 및 캐시 입력 6,456,960토큰이 포함된다. 따라서 101,268은 **채택한 분류 한 번**의 무캐시 측정값이며 작업 전체 비용은 아니다. 중간 집계 이후 기록·답변 비용은 포함하지 않았다.

[직접 HTTP로 저장한 그림](http://localhost:5174/drawing/56be0b66-9e63-4c90-a1c8-78fa725ae8ea)은 기존 분류표나 그림을 복사하지 않고 Study 노트 188개의 제목·소제목·본문 발췌에서 새로 만들었다. 개념에는 출처인 Notion **페이지** 링크가 있다. 저장 후 다시 열어 보낸 요소 923개가 그대로인지 검증한 다음 원본과 대조했다. 둘 다 11과목·35단원·385개 개념·36개 개념 관계지만, 띄어쓰기·대소문자 등을 정규화한 뒤 일치한 개념 이름은 **159/385**, 양 끝 개념명과 방향이 같은 관계는 **6/36**이었다. 이름이 다른 유사 개념은 이 집계에 포함하지 않았다.

같은 그림 저장본(요소 923개)에서 **‘TCP 재전송’에 지정한 Notion 링크가 이미 연결돼 있는지** 확인했다. 두 경로 모두 같은 결론을 냈다. 아래는 요청·인증·스크립트 작성 비용을 제외하고, 모델에 입력할 **결과 본문 한 번**을 `o200k_base`로 센 값이다.

| 결과를 전달하는 방식 | 결과 본문 | 입력 토큰 | MCP 응답 대비 추가 토큰 |
|---|---|---:|---:|
| MCP의 `add_concept`가 기존 링크를 확인 | 변경 없음 메시지 | 13 | 기준 |
| 직접 API로 읽은 그림을 모델이 확인 | 공백을 제거한 전체 `scene` JSON | 274,991 | +274,978 |
| 직접 API로 읽고 스크립트가 링크를 확인 | MCP와 같은 변경 없음 메시지 | 13 | 0 |

전체 작업의 15,560,063토큰은 캐시 재사용 입력 15,181,696개, 미캐시 입력 333,418개, 출력 44,949개로 구성된다. 별도로 기록한 4,136,262토큰은 이후 MCP 미사용 시나리오를 분석하고 답변할 때 사용한 양이다.

### 실험에서 얻은 설계 판단

링크 중복 확인에서는 Java와 직접 HTTP 스크립트 모두 모델에 13토큰으로 같은 결과를 전달했다. 그림 전체를 읽고 비교하는 일을 코드가 맡으면 모델은 짧은 결과만 읽어도 된다. 반면 개념 추출을 독립적으로 두 번 수행했을 때는 이름이 일치한 개념이 159개였으므로, 저장 방식의 효율을 비교하려면 두 실행에 **같은 개념·관계 목록**을 입력해야 한다.

### 0.2.0에서 같은 그림을 그리는 비용

전체 그림을 요청하면 Codex가 확정한 개념과 근거를 묶어 `apply_knowledge_tree`를 호출한다. `id`는 대상 그림, `paths`는 [과목, 대단원, 개념] 경로들의 배열이다. `relations`에 관계를, `notionUrls`에 반영할 개념 ID별 링크를 선택적으로 전달한다. Java가 기존 요소와 비교한 뒤 변경이 있으면 같은 버전을 기준으로 한 번 저장하고 재조회한다. 같은 입력을 다시 보내면 변경 건수는 0이다.

같은 빈 그림과 같은 개념 경로 385개·관계 36개를 준비하고, 배포용 Java JAR에 실제 MCP 요청을 보냈다. genieDraw HTTP 요청은 로컬 테스트 서버가 처리했다. 두 방식 모두 노드, 부모·자식 연결, 관계 방향, 라벨, 근거, 출처가 같은 요소 923개를 만들었다.

| 편집 단계의 측정값 | 개별 도구 | 일괄 도구 |
|---|---:|---:|
| MCP 호출 수 | 421 | 1 |
| 그림 저장 횟수 | 421 | 1 |
| 도구 이름·인자 토큰 | 45,363 | 31,617 |
| 도구 응답 본문 토큰 | 11,053 | 46 |
| 요청과 응답의 합 | **56,416** | **31,663** |

편집 메시지에서 **24,753토큰(43.9%)**이 줄었다. `o200k_base`로 메시지별 본문을 센 수치다. 모델의 대화 기록, 추론, 캐시와 Notion 분류 작업은 측정 범위 밖이다. 기존 스킬의 편집 후 `open_drawing`은 이 실험에서 응답에 269,807토큰을 더 사용했다. 일괄 도구는 같은 확인을 Java 안에서 수행해 요약만 반환한다. Notion 개념 링크 385개를 함께 적용한 실험에서도 두 결과의 URL은 일치했고 편집 호출은 806회에서 1회로 줄었다.

재현하려면 저장소 루트에서 `python3 scripts/benchmark-knowledge-tree.py`를 실행한다. `--with-links`로 개념 링크를 포함하며, 토큰을 세려면 로컬 jtokkit 1.1.0 JAR을 `--jtokkit`으로 지정할 수 있다. 동일 입력 재실행, 잘못된 관계 입력, 저장 충돌, 저장 후 재조회에서 변경이 누락되는 경우도 함께 검사한다. [벤치마크 코드](scripts/benchmark-knowledge-tree.py)

**실제 모델 사용량**은 경로 2개·관계 1개로 별도 측정했다. Codex CLI 0.166.0, `gpt-6-astra` medium, 같은 프롬프트와 빈 그림으로 두 세션을 실행하고 각각의 `turn.completed.usage`를 읽었다. 두 결과의 개념·관계·출처는 일치했다.

| 모드 | MCP 호출 | 전체 입력 | 그중 캐시 입력 | 출력 | 입력+출력 |
|---|---:|---:|---:|---:|---:|
| 개별 | 3 | 64,692 | 47,872 | 288 | 64,980 |
| 일괄 | 1 | 64,338 | 57,856 | 268 | 64,606 |

이 소규모 사례에서 줄어든 전체 사용량은 **374토큰(0.58%)**이었다. 개별 모드부터 각 한 번씩 실행해 캐시 사용량도 달랐다. 표는 같은 그림을 완성한 두 세션의 사용량이며, 사전 진단 실행은 제외했다. 385개 경로 전체에 대한 모델 세션 사용량은 측정하지 않았다.

## 첫 실습

공부 메모 한 건을 읽고 개념의 위치와 서로 결합된 내용을 제안하는 [분류 스킬](plugins/knowledge-tree-connection/skills/classify-study-note/SKILL.md)을 실습한다. 화면에 표시할 플러그인 이름은 **Knowledge Tree connection**, 패키지 식별자는 `knowledge-tree-connection`이다.

스킬 파일 맨 위의 YAML에는 `name`과 `description`이 들어간다. 이름은 `classify-study-note`이고, 설명은 **어떤 요청에서 사용할지**를 정한다. 그 아래 본문이 **메모에서 무엇을 보고 어떤 결과를 줄지** 정하는 규칙이다. [분류 판단 기준](<plugins/knowledge-tree-connection/skills/classify-study-note/references/분류 판단 기준.md>) · [전공 분류 근거](<plugins/knowledge-tree-connection/skills/classify-study-note/references/전공 분류 근거.md>) · [OpenAI 스킬 작성 가이드](https://developers.openai.com/plugins/build/skills)

설치한 뒤 새 Codex 채팅에서 `$`를 입력하고 `classify-study-note`를 선택한다. 첫 입력으로 “TCP는 세그먼트 손실을 복구하기 위해 재전송한다”를 사용한다. 두 번째 입력에는 “재전송 로직을 바꾼 뒤 회귀 테스트를 작성했다”를 덧붙인다. 통신과 소프트웨어 검증이 각각 어디에 놓이고 어떤 관계로 설명되는지 비교한다.

## 로컬 플러그인 설치

포함된 서버 JAR을 실행하려면 Java 25 이상이 필요하다. genieDraw 웹앱은 별도로 실행하고, 웹앱 주소가 기본값 `http://localhost:5174`와 다르면 설치 전에 `mcp.json`의 `GENIEDRAW_BASE_URL`을 맞춘다. Notion 노트를 읽으려면 Codex에서 해당 페이지에 접근할 수 있도록 Notion도 연결한다. 저장소 루트에서 다음 명령을 실행하고 새 채팅을 연다.

```sh
codex plugin marketplace add .
codex plugin add knowledge-tree-connection@knowledge-tree-local
```

새 채팅에서 먼저 “genieDraw의 `list_drawings`로 내 그림 이름과 ID를 보여줘”라고 요청한다. 목록에서 ID 하나를 고르면 그 그림으로 실습할 수 있다. README의 `localhost` 그림 링크는 사례를 저장한 로컬 워크스페이스에서 열린다.

[plugin.json](plugins/knowledge-tree-connection/plugin.json)이 스킬을 패키징하고 [마켓플레이스 목록](.agents/plugins/marketplace.json)이 Codex에 패키지 위치를 알려 준다. 전체 그림을 그릴 때는 `$draw-knowledge-tree`에 그림 ID와 함께 “현재 분류표 전체와 근거가 있는 개념 관계를 그려줘”라고 요청한다. 실선은 과목·대단원·개념의 분류를, 이름이 붙은 점선은 공부 기록에 근거한 개념 사이의 관계를 나타낸다.
