# StudyAgent 새 세션 인수인계

2026-11-13 실습 기록. 플러그인 0.2.0은 `0a1e45c`에 있다. 직접 작성 중인 [StudyAgent.java](StudyAgent.java)는 과목·대단원·개념 경로를 출력하며, 파일 상단에 원문 입력용 `StudyNote` 레코드를 작성한 상태다.

단계별 예제는 [그림 반영](examples/drawing-apply/agent/StudyAgent.java), [여러 대단원 선택](examples/unit-selection/agent/StudyAgent.java), [Notion 원문과 출처 반영](examples/notion-note/agent/StudyAgent.java) 순서다. 마지막 예제를 실행하려면 저장소 루트에서 다음 명령을 사용한다.

```bash
java -cp plugins/knowledge-tree-connection/mcp/geniedraw/geniedraw-mcp.jar \
  agent/examples/notion-note/agent/StudyAgent.java --units=u1 \
  --note-file=agent/examples/notion-note/study-81.json
```

## 목표

Notion의 **코딩 페이지 → Study**에서 가져온 공부 메모를 기존 지식 나무와 비교한다. Codex는 메모에서 근거 구절을 찾아 **재사용 / 새 개념 제안 / 판단 보류** 중 하나를 제안한다. Java는 응답을 검증하고, 사용자가 확정한 개념 경로와 출처 링크를 선택한 genieDraw 그림에 반영한다. 사용자가 Java 코드를 직접 작성하며, 한 번에 한 단계씩 배운다.

## 실습 시작 시점

- **플러그인** — `knowledge-tree-connection`에 메모 분류와 그리기 스킬이 있다. Codex는 Java MCP 서버와 표준 입출력으로 통신한다. 서버는 `mcp.json`의 `GENIEDRAW_BASE_URL`에서 웹앱 주소를 읽어 HTTP 요청을 보낸다. 현재 설정은 `http://localhost:5174`다. 그림 목록 조회, ID로 열기, 개념·경로·관계 편집이 구현됐다. `apply_knowledge_tree`는 확정된 경로·관계·링크를 한 호출로 받아 변경이 있으면 저장하고 다시 열어 확인한다. [실행 설정](../plugins/knowledge-tree-connection/mcp.json) · [도구 목록과 흐름](../README.md)
- **실제 데이터와 대상 그림** — Study 노트 188편에서 11과목, 35대단원, 385개 개념, 36개 개념 관계를 정리했다. 원래 작업한 그림은 [StudyTree](http://localhost:5174/drawing/cffceaeb-0fc1-4cdc-ac1c-19e0a55ef573)이고, [직접 HTTP로 그린 그림](http://localhost:5174/drawing/56be0b66-9e63-4c90-a1c8-78fa725ae8ea)은 비교 실험에 썼다. 그림 링크는 로컬 웹앱을 실행해야 열린다. [개념과 부모 ID](../data/taxonomy.json) · [노트별 색인](../data/coding-study-index.json)
- **작성한 Java 에이전트** — 터미널에서 메모를 입력하면 `StudyAgent`가 메모와 실습 후보 세 개를 `codex exec`에 전달한다. 스키마가 출력 필드 `decision`, `id`, `evidence`, `reason`을 정하고, Jackson이 표준 출력으로 받은 JSON을 Java의 `Reply`로 변환한다. `switch (decision)`은 재사용 ID를 후보와 대조하고, 새 개념 제안과 판단 보류는 이유를 출력한다. 현재 실행은 여기서 끝난다. [StudyAgent.java](StudyAgent.java) · [응답 스키마](decision.schema.json)
- **마지막 실습 위치** — Java의 후보는 아직 `demo-17`, `demo-42`, `demo-58`로 직접 적혀 있다. 이를 실제 개념으로 교체하는 코드와 `--list-candidates` 실행은 지난 세션에서 임시 복사본으로 확인했다. 저장소 코드에는 직접 작성할 차례다.

## 실습 순서

1. **먼저 후보 목록만 읽는다.** [StudyAgent.java](StudyAgent.java)의 `// 실습용 후보`부터 `String concepts` 텍스트 블록 끝까지를 교체한다. `taxonomy.json`의 `nodes`에서 `type`이 `개념`이고 `parentId`가 `u1`인 항목을 `ID | 이름` 한 줄씩으로 만든다. `--list-candidates`로 실행하면 목록을 출력하고 `ProcessBuilder` 앞에서 종료하도록 한다. `u1`은 첫 연습에 사용할 **신뢰성 있는 전달** 대단원이다.
2. **메모 한 줄로 실제 ID 분류를 확인한다.** 프롬프트의 “한 줄씩 출력”을 스키마에 맞는 JSON 응답 지시로 맞추고, 새 개념·판단 보류의 `id`는 JSON `null`로 정한다. TCP 재전송을 명시한 메모로 실행해 `재사용`, `c1`, 원문에 있는 근거 구절이 돌아오는지 확인한다.
3. **확정한 결과를 MCP에 연결한다.** Java에서 검증한 개념 ID로 부모를 따라 과목·대단원·개념 경로를 만든다. 새 개념 제안은 이름과 넣을 위치를 확인하고, 판단 보류는 이유를 보여 준 뒤 끝낸다. 사용자가 대상 그림과 반영 내용을 확정하면 해당 그림 ID, 경로, 선택한 Notion 링크로 기존 MCP 도구를 호출하고 저장 결과를 확인한다.
4. **한 메모가 끝까지 처리되면 범위를 넓힌다.** 여러 대단원의 후보 선택과 Notion 원문 입력을 연결한다. 토큰 효과는 같은 메모와 후보, 같은 결과를 기준으로 비교한다.

1단계를 작성한 후 저장소 루트에서 실행한다.

```bash
java -cp plugins/knowledge-tree-connection/mcp/geniedraw/geniedraw-mcp.jar \
  agent/StudyAgent.java --list-candidates
```

기대하는 출력은 여섯 줄이다.

```text
c1 | TCP 재전송
c2 | TCP의 손실 복구
c3 | TCP 흐름 제어
c4 | 왕복 시간(RTT)
c5 | 재전송 타임아웃(RTO)
c6 | 중복 ACK
```

## 토큰 측정에서 확인한 범위

같은 385개 개념 경로·36개 관계를 편집할 때 개별 MCP 호출 421회를 일괄 호출 1회로 줄였다. 도구 요청·응답 본문은 56,416 → 31,663토큰으로 43.9% 줄었다. 별도의 소규모 모델 세션 비교에서는 전체 사용량 차이가 374토큰(0.58%)이었다. 첫 작업 전체의 15,560,063토큰과 이후 가정 분석의 4,136,262토큰은 서로 다른 작업의 집계다. 현재 Java 에이전트의 전체 토큰 절감률은 아직 측정 전이다. [측정 방식과 결과](../README.md)
