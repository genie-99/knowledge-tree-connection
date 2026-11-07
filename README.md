# Knowledge Tree connection

컴퓨터 공부 메모를 지식 분야별로 정리하고, 내가 지정한 **genieDraw** 워크스페이스의 그림에 노드로 추가하는 플러그인을 만드는 프로젝트다. genieDraw는 Excalidraw를 참고해 직접 만든 드로잉 사이트다.

## 첫 실습

공부 메모 한 건을 읽고 개념의 위치와 서로 결합된 내용을 제안하는 [분류 스킬](plugins/knowledge-tree-connection/skills/classify-study-note/SKILL.md)을 실습한다. 화면에 표시할 플러그인 이름은 **Knowledge Tree connection**, 패키지 식별자는 `knowledge-tree-connection`이다.

스킬 파일 맨 위의 YAML에는 `name`과 `description`이 들어간다. 이름은 `classify-study-note`이고, 설명은 **어떤 요청에서 사용할지**를 정한다. 그 아래 본문이 **메모에서 무엇을 보고 어떤 결과를 줄지** 정하는 규칙이다. [프로젝트 분류 기준](<전공 분류 근거.md>) · [OpenAI 스킬 작성 가이드](https://developers.openai.com/plugins/build/skills)

설치한 뒤 새 Codex 채팅에서 `$`를 입력하고 `classify-study-note`를 선택한다. 첫 입력으로 “TCP는 세그먼트 손실을 복구하기 위해 재전송한다”를 사용한다. 두 번째 입력에는 “재전송 로직을 바꾼 뒤 회귀 테스트를 작성했다”를 덧붙인다. 통신과 소프트웨어 검증이 각각 어디에 놓이고 어떤 관계로 설명되는지 비교한다.

## 로컬 플러그인 설치

이 저장소를 내려받은 뒤, 저장소 루트에서 다음 명령을 실행하고 새 채팅을 연다.

```sh
codex plugin marketplace add .
codex plugin add knowledge-tree-connection@knowledge-tree-local
```

[plugin.json](plugins/knowledge-tree-connection/plugin.json)이 스킬을 패키징하고 [마켓플레이스 목록](.agents/plugins/marketplace.json)이 Codex에 패키지 위치를 알려 준다. 0.1.0은 분류와 관계 설명을 연습하는 버전이다. 다음 손코딩 단계는 지정한 genieDraw 그림을 읽고 수정하는 MCP 도구다. [OpenAI 플러그인 패키징 가이드](https://developers.openai.com/plugins/build/plugins)
