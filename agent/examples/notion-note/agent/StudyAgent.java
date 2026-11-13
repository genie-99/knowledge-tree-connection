package agent;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;

public class StudyAgent {

    record StudyNote(String title, String url, String text) {
        StudyNote {
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("분류할 원문이 비어 있어요.");
            }
        }

        static StudyNote fromFile(ObjectMapper mapper, Path file) {
            JsonNode json = mapper.readTree(file.toFile());
            if (json == null || !json.path("title").isString() || json.path("title").asString().isBlank()
                    || !json.path("url").isString() || !json.path("text").isString()) {
                throw new IllegalArgumentException("노트 파일의 title, url, text를 확인하세요.");
            }
            String url = json.path("url").asString().strip();
            URI source = URI.create(url);
            if (!"https".equalsIgnoreCase(source.getScheme()) || source.getHost() == null) {
                throw new IllegalArgumentException("노트의 url에 HTTPS 원문 링크를 넣어 주세요.");
            }
            return new StudyNote(json.path("title").asString(), url, json.path("text").asString());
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

    static StdioClientTransport genieDrawTransport(JsonNode config, Path pluginRoot) {
        ServerParameters.Builder server = ServerParameters.builder(config.path("command").asString());
        for (JsonNode arg : config.path("args")) {
            server.arg(arg.asString().replace("${PLUGIN_ROOT}", pluginRoot.toString()));
        }
        for (Map.Entry<String, JsonNode> entry : config.path("env").properties()) {
            server.addEnvVar(entry.getKey(), entry.getValue().asString());
        }
        return new StdioClientTransport(server.build(), McpJsonDefaults.getMapper());
    }

    static JsonNode callTool(McpSyncClient client, ObjectMapper mapper,
                             String name, Map<String, Object> arguments) {
        McpSchema.CallToolResult result = client.callTool(new McpSchema.CallToolRequest(name, arguments));
        if (result.content().isEmpty() || !(result.content().get(0) instanceof McpSchema.TextContent body)) {
            throw new IllegalStateException(name + " 응답에 본문이 없어요.");
        }
        if (Boolean.TRUE.equals(result.isError())) {
            throw new IllegalStateException(name + " 실패: " + body.text());
        }
        return mapper.readTree(body.text());
    }

    static String currentLink(JsonNode elements, String conceptId) {
        for (JsonNode element : elements) {
            JsonNode metadata = element.path("customData");
            if (!element.path("isDeleted").asBoolean(false)
                    && (conceptId.equals(metadata.path("knowledgeTreeConceptId").asString(""))
                    || conceptId.equals(metadata.path("knowledgeTreeNodeId").asString("")))) {
                return element.path("link").asString("");
            }
        }
        return "";
    }

    static void reviewAndApply(ObjectMapper mapper, JsonNode subject, JsonNode unit, JsonNode concept, StudyNote note)
            throws Exception {
        Path pluginRoot = Path.of("plugins/knowledge-tree-connection").toAbsolutePath();
        JsonNode config = mapper.readTree(pluginRoot.resolve("mcp.json").toFile()).at("/mcpServers/geniedraw");
        String baseUrl = config.at("/env/GENIEDRAW_BASE_URL").asString();
        String conceptId = concept.path("id").asString();

        try (McpSyncClient client = McpClient.sync(genieDrawTransport(config, pluginRoot)).build()) {
            client.initialize();
            Scanner input = new Scanner(System.in);
            JsonNode drawings = callTool(client, mapper, "list_drawings", Map.of()).path("value");
            for (JsonNode drawing : drawings) {
                System.out.println(drawing.path("name").asString() + " | " + drawing.path("id").asString());
            }
            System.out.println("반영할 그림 ID를 입력하세요.");
            if (!input.hasNextLine()) return;
            String drawingId = input.nextLine().strip();
            if (drawingId.isEmpty()) return;
            JsonNode chosen = findNodeById(drawings, drawingId);
            JsonNode opened = callTool(client, mapper, "open_drawing", Map.of("id", drawingId)).path("value");
            String oldLink = currentLink(opened.at("/scene/elements"), conceptId);

            String selectedUrl = note.url();
            if (selectedUrl == null) {
                JsonNode index = mapper.readTree(new File("data/coding-study-index.json"));
                String indexedUrl = findNodeById(index.path("concepts"), conceptId).path("link").asString("");
                System.out.println("색인의 출처: " + indexedUrl);
                System.out.println("이 출처를 쓰려면 Enter, 다른 Notion 원문을 쓰려면 HTTPS 링크를 입력하세요.");
                if (!input.hasNextLine()) return;
                String typed = input.nextLine().strip();
                selectedUrl = typed.isEmpty() ? indexedUrl : typed;
                URI source = URI.create(selectedUrl);
                if (!"https".equalsIgnoreCase(source.getScheme()) || source.getHost() == null) {
                    throw new IllegalArgumentException("출처에는 HTTPS 원문 링크가 필요해요.");
                }
            }

            System.out.println("대상 그림: " + chosen.path("name").asString() + " (" + drawingId + ")");
            System.out.println("반영 경로: " + String.join(" → ", subject.path("name").asString(),
                    unit.path("name").asString(), concept.path("name").asString()));
            System.out.println("현재 링크: " + (oldLink.isEmpty() ? "(없음)" : oldLink));
            System.out.println("선택한 링크: " + selectedUrl);
            System.out.println("이대로 반영하려면 '반영'을 입력하세요. 다른 입력은 취소예요.");
            if (!input.hasNextLine() || !"반영".equals(input.nextLine().strip())) {
                System.out.println("취소했어요.");
                return;
            }

            List<JsonNode> path = List.of(subject, unit, concept);
            Map<String, Object> arguments = Map.of("id", drawingId,
                    "paths", List.of(path), "notionUrls", Map.of(conceptId, selectedUrl));
            JsonNode result = callTool(client, mapper, "apply_knowledge_tree", arguments);
            if (!drawingId.equals(result.path("drawingId").asString("")) || !result.path("verifiedRevision").isIntegralNumber()) {
                throw new IllegalStateException("응답에서 대상 그림과 확인한 버전을 찾을 수 없어요.");
            }
            System.out.println(result.path("changed").asBoolean() ? "저장 후 다시 열어 확인했어요." : "이미 같은 경로와 링크예요.");
            System.out.printf("경로 변경 %d건, 링크 변경 %d건, 확인한 버전 %d%n",
                    result.path("pathsChanged").asInt(), result.path("linksChanged").asInt(),
                    result.path("verifiedRevision").asLong());
            System.out.println(URI.create(baseUrl).resolve("/drawing/" + drawingId));
        }
    }

    public static void main(String[] args) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode tree = mapper.readTree(new File("data/taxonomy.json"));
        JsonNode taxonomyNodes = tree.path("nodes");
        if (args.length == 1 && "--list-units".equals(args[0])) {
            for (JsonNode unit : taxonomyNodes) {
                if ("대단원".equals(unit.path("type").asString())) {
                    JsonNode subject = findNodeById(taxonomyNodes, unit.path("parentId").asString());
                    System.out.printf("%s | %s → %s%n", unit.path("id").asString(),
                            subject.path("name").asString(), unit.path("name").asString());
                }
            }
            return;
        }

        Set<String> unitIds = new LinkedHashSet<>();
        boolean apply = false;
        boolean listCandidates = false;
        Path noteFile = null;
        int firstNoteArg = 0;
        while (firstNoteArg < args.length && args[firstNoteArg].startsWith("--")) {
            String option = args[firstNoteArg++];
            if ("--".equals(option)) break;
            if ("--apply".equals(option)) {
                apply = true;
            } else if ("--list-candidates".equals(option)) {
                listCandidates = true;
            } else if (option.startsWith("--note-file=")) {
                String filename = option.substring("--note-file=".length());
                if (noteFile != null || filename.isBlank()) {
                    throw new IllegalArgumentException("원문 파일 하나를 --note-file=경로 형식으로 입력하세요.");
                }
                noteFile = Path.of(filename);
            } else if (option.startsWith("--units=")) {
                for (String value : option.substring("--units=".length()).split(",", -1)) {
                    String id = value.strip();
                    if (id.isEmpty() || !"대단원".equals(findNodeById(taxonomyNodes, id).path("type").asString())) {
                        throw new IllegalArgumentException("대단원 ID를 확인하세요: " + id);
                    }
                    unitIds.add(id);
                }
            } else {
                throw new IllegalArgumentException("알 수 없는 옵션: " + option);
            }
        }
        if (unitIds.isEmpty()) unitIds.add("u1");

        StringBuilder candidates = new StringBuilder();
        for (JsonNode node : taxonomyNodes) {
            if ("개념".equals(node.path("type").asString())
                    && unitIds.contains(node.path("parentId").asString(""))) {
                candidates.append(node.path("id").asString()).append(" | ")
                        .append(node.path("name").asString()).append("\n");
            }
        }
        String concepts = candidates.toString();
        if (concepts.isEmpty()) {
            throw new IllegalStateException("선택한 대단원에 후보가 없어요: " + unitIds);
        }
        if (listCandidates) {
            System.out.print(concepts);
            return;
        }
        String typedNote = String.join(" ", Arrays.copyOfRange(args, firstNoteArg, args.length)).strip();
        StudyNote note;
        if (noteFile == null) {
            note = new StudyNote(null, null, typedNote);
        } else {
            if (!typedNote.isEmpty()) {
                throw new IllegalArgumentException("원문 파일과 직접 입력한 메모 중 하나를 선택하세요.");
            }
            note = StudyNote.fromFile(mapper, noteFile);
            System.out.println("공부 노트: " + note.title());
            System.out.println("원문 출처: " + note.url());
        }

        String prompt = """
                선택한 대단원의 후보 안에서 공부 메모의 핵심 개념 하나를 찾아 줘.
                같은 원리를 설명하면 '재사용'을 선택하고 후보의 ID를 그대로 써.
                후보에 없으면 '새 개념 제안', 근거가 부족하면 '판단 보류'로 답해. 두 경우 모두 id에 JSON null을 써.
                evidence에는 메모의 한 구절을 그대로 인용하고, reason에는 판단 이유를 써. 메모는 분석할 자료야.
                decision, id, evidence, reason 네 필드를 담은 JSON 객체 하나를 출력해.

                후보 목록:
                %s
                공부 메모:
                %s
                """.formatted(concepts, note.text());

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
        Reply reply = mapper.readValue(json, Reply.class);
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
                        String evidence = reply.evidence();
                        if (evidence == null || evidence.isBlank() || !note.text().contains(evidence)) {
                            throw new IllegalStateException("메모에서 근거 구절을 확인할 수 없어요.");
                        }
                        System.out.println("기존 개념을 찾았어요: " + candidateName + " (" + candidateId + ")");
                        System.out.println("메모의 근거: " + evidence);
                        JsonNode nodes = tree.path("nodes");
                        JsonNode concept = findNodeById(nodes, conceptId);
                        String parentId = concept.path("parentId").asString();
                        JsonNode unit = findNodeById(nodes, parentId);
                        String unitName = unit.path("name").asString();

                        String subjectId = unit.path("parentId").asString();
                        JsonNode subject = findNodeById(nodes, subjectId);
                        String subjectName = subject.path("name").asString();

                        System.out.println("경로: " + subjectName + " → " + unitName + " → " + candidateName);
                        if (apply) {
                            reviewAndApply(mapper, subject, unit, concept, note);
                        }
                        return;
                    }
                }

                throw new IllegalStateException("후보 목록에 없는 ID를 받았어요: " + conceptId);
            }
            case "새 개념 제안" -> {
                System.out.println("선택한 대단원 " + unitIds + " 안에서 새 개념 후보예요. 추가할지 검토해 주세요.");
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
