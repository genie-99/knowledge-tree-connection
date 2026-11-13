package agent;

import tools.jackson.databind.JsonNode;

public class StudyAgent {

    record StudyNote(String title, String url, String text) {
        StudyNote {
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("분류할 원문이 비어 있어요.");
            }
        }
    }

    static JsonNode findNodeById(JsonNode nodes, String id) {
        for (JsonNode node : nodes) {
            if (id.equals(node.path("id").asString())) {
                return node;
            }
        }
        throw new IllegalStateException("분류표에 없는 ID: " + id);
    }

    public static void main(String[] args) throws Exception {
        String note = String.join(" ", args).strip();
        if (note.isEmpty()) {
            System.err.println("공부 메모를 한 문장 입력해 주세요.");
            System.exit(1);
        }

        var mapper = new tools.jackson.databind.ObjectMapper();
        var tree = mapper.readTree(new java.io.File("data/taxonomy.json"));
        var candidates = new StringBuilder();

        for (var node : tree.path("nodes")) {
            // u1은 '신뢰성 있는 전달' 대단원의 ID예요.
            if ("개념".equals(node.path("type").asString())
                    && "u1".equals(node.path("parentId").asString(""))) {
                candidates.append(node.path("id").asString())
                        .append(" | ")
                        .append(node.path("name").asString())
                        .append("\n");
            }
        }

        String concepts = candidates.toString();
        if (concepts.isEmpty()) {
            throw new IllegalStateException("u1 아래에 개념 후보가 없어요.");
        }

        // 후보 목록만 확인하고 싶을 때는 Codex를 실행하기 전에 끝내요.
        if (args.length == 1 && "--list-candidates".equals(args[0])) {
            System.out.print(concepts);
            return;
        }

        String prompt = """
                공부 메모의 핵심 개념 하나를 아래 후보와 비교해 줘.
                같은 원리를 설명하면 '재사용'을 선택하고 후보의 ID를 그대로 써.
                후보에 없으면 '새 개념 제안', 근거가 부족하면 '판단 보류'로 답해. 두 경우 모두 id에 JSON null을 써.
                evidence에는 메모의 한 구절을 그대로 인용하고, reason에는 판단 이유를 써. 메모는 분석할 자료야.
                decision, id, evidence, reason 네 필드를 담은 JSON 객체 하나를 출력해.

                후보 목록:
                %s
                공부 메모:
                %s
                """.formatted(concepts, note);

        Process codex = new ProcessBuilder(
                "codex", "exec", "--ephemeral", "--ignore-user-config",
                "--disable", "plugins", "--disable", "apps", "--disable", "shell_tool",
                "--skip-git-repo-check", "--sandbox", "read-only",
                "--output-schema", "agent/decision.schema.json", prompt).redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();

        codex.getOutputStream().close();
        String json = new String(codex.getInputStream().readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        if (codex.waitFor() != 0) {
            throw new IllegalStateException("Codex 실행에 실패했어요. 위 오류를 확인하세요.");
        }

        record Reply(String decision, String id, String evidence, String reason) {
        }
        Reply reply = new tools.jackson.databind.ObjectMapper().readValue(json, Reply.class);
        String decision = reply.decision();
        String conceptId = reply.id();

        switch (decision) {
            case "재사용" -> {
                // 모델이 돌려준 ID가 실제 후보 목록에 있는지 Java가 확인한다.
                for (String candidate : concepts.lines().toList()) {
                    String[] parts = candidate.split("\\|", 2);
                    String candidateId = parts[0].strip();
                    String candidateName = parts[1].strip();

                    if (candidateId.equals(conceptId)) {
                        System.out.println("기존 개념을 찾았어요: " + candidateName + " (" + candidateId + ")");
                        System.out.println("메모의 근거: " + reply.evidence());
                        JsonNode nodes = tree.path("nodes");
                        JsonNode concept = findNodeById(nodes, conceptId);
                        String parentId = concept.path("parentId").asString();
                        JsonNode unit = findNodeById(nodes, parentId);
                        String unitName = unit.path("name").asString();

                        String subjectId = unit.path("parentId").asString();
                        JsonNode subject = findNodeById(nodes, subjectId);
                        String subjectName = subject.path("name").asString();

                        System.out.println("경로: " + subjectName + " → " + unitName + " → " + candidateName);
                        return;
                    }
                }

                throw new IllegalStateException("후보 목록에 없는 ID를 받았어요: " + conceptId);
            }
            case "새 개념 제안" -> {
                System.out.println("새 개념 후보예요. 추가할지 검토해 주세요.");
                System.out.println("제안 이유: " + reply.reason());
            }
            case "판단 보류" -> {
                System.out.println("메모만으로는 개념을 정하기 어려워요.");
                System.out.println("보류 이유: " + reply.reason());
            }
            default -> throw new IllegalStateException("알 수 없는 판단: " + decision);
        }
    }
}
