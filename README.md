# Knowledge Tree connection

컴퓨터 공부 메모를 지식 분야별로 정리하고, 내가 지정한 **genieDraw** 워크스페이스의 그림에 노드로 추가하는 플러그인을 만드는 프로젝트다. genieDraw는 Excalidraw를 참고해 직접 만든 드로잉 사이트다.

## 첫 실습

공부 메모 한 건을 읽고 분류 경로를 제안하는 스킬부터 작성한다. [첫 SKILL.md](plugins/knowledge-tree-connection/skills/classify-study-note/SKILL.md)를 열고 두 번째 `---` 아래에 첫 분류 규칙을 한 문장으로 적는다. 화면에 표시할 플러그인 이름은 **Knowledge Tree connection**, 패키지 식별자는 `knowledge-tree-connection`이다.

스킬 파일 맨 위의 YAML에 `name`과 `description`을 적는다. 이름은 `classify-study-note`이고, 설명에는 **어떤 요청에서 사용할지**를 쓴다. 그 아래 본문에는 **메모에서 무엇을 보고 분야를 선택하는지**를 자기 말로 적는다. [프로젝트 분류 기준](<전공 분류 근거.md>) · [OpenAI 스킬 작성 가이드](https://developers.openai.com/plugins/build/skills)

첫 입력으로 “TCP는 세그먼트 손실을 복구하기 위해 재전송한다”를 사용한다. 응답에서 어떤 분야를 골랐는지, 왜 그렇게 골랐는지 확인한다. 두 번째 입력에는 “재전송 로직을 바꾼 뒤 회귀 테스트를 작성했다”를 덧붙여 통신 원리와 소프트웨어 검증을 구분하는지 살펴본다.

이 실습에서 동작을 확인한 스킬을 플러그인으로 패키징한다. 다음 단계에서는 genieDraw 그림을 읽고 수정하는 MCP 도구를 연결한다. [OpenAI 플러그인 패키징 가이드](https://developers.openai.com/plugins/build/plugins)
