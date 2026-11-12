import io.modelcontextprotocol.spec.McpSchema;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

record GenieDrawBatchRequest(String drawingId, List<List<Map<String, String>>> paths,
                             List<Map<String, String>> relations, Map<String, String> notionUrls) {
    private static final Set<String> FIELDS = Set.of("id", "paths", "relations", "notionUrls");
    private static final List<String> RELATION_FIELDS = List.of("fromConceptId", "toConceptId", "label", "evidence");

    // 단일 도구에서 공개하는 경로·관계 입력 형식을 일괄 도구도 그대로 사용한다.
    static McpSchema.Tool tool(McpSchema.Tool pathTool, McpSchema.Tool relationTool) {
        var pathFields = pathTool.inputSchema().properties();
        var relationFields = new LinkedHashMap<>(relationTool.inputSchema().properties());
        relationFields.remove("id");
        var relationSchema = Map.of("type", "object", "properties", relationFields,
                "required", RELATION_FIELDS, "additionalProperties", false);
        Map<String, Object> fields = Map.of(
                "id", pathFields.get("id"),
                "paths", Map.of("type", "array", "items", pathFields.get("path")),
                "relations", Map.of("type", "array", "items", relationSchema),
                "notionUrls", Map.of("type", "object", "description", "이번 경로에 포함된 개념 ID별로 적용할 HTTPS 링크",
                        "additionalProperties", Map.of("type", "string", "format", "uri")));
        return McpSchema.Tool.builder().name("apply_knowledge_tree")
                .description("그림 ID와 확정된 경로 목록, 선택적 관계·링크를 한 번에 반영합니다. 변경 시 한 번 저장하고 다시 열어 검증한 요약을 반환합니다. 목록 밖의 요소는 삭제하지 않습니다.")
                .inputSchema(new McpSchema.JsonSchema("object", fields, List.of("id", "paths"), false, null, null))
                .build();
    }

    static GenieDrawBatchRequest parse(Map<String, Object> args) {
        if (args == null || !FIELDS.containsAll(args.keySet()) || !(args.get("paths") instanceof List<?> rawPaths)) {
            throw new IllegalArgumentException("id와 paths 배열, 선택 항목 relations와 notionUrls를 확인해 주세요.");
        }
        String drawingId = GenieDrawMcpServer.requiredText(args, "id");
        var nodes = new LinkedHashMap<String, Map<String, String>>();
        var pathsByConcept = new LinkedHashMap<String, List<Map<String, String>>>();
        for (Object raw : rawPaths) {
            var path = GenieDrawMcpServer.validatePath(raw);
            for (var node : path) {
                var previous = nodes.putIfAbsent(node.get("id"), node);
                if (previous != null && !previous.equals(node)) {
                    throw new IllegalArgumentException("같은 노드 ID에 서로 다른 정의가 있습니다: " + node.get("id"));
                }
            }
            pathsByConcept.putIfAbsent(path.getLast().get("id"), path);
        }

        if (!(args.getOrDefault("relations", List.of()) instanceof List<?> rawRelations)) {
            throw new IllegalArgumentException("relations에 관계 목록을 입력해 주세요.");
        }
        var relationsByEndpoints = new LinkedHashMap<List<String>, Map<String, String>>();
        for (Object raw : rawRelations) {
            if (!(raw instanceof Map<?, ?> fields) || !Set.of("fromConceptId", "toConceptId", "label", "evidence", "sourceUrl")
                    .containsAll(fields.keySet())) {
                throw new IllegalArgumentException("relations 항목의 필드를 확인해 주세요.");
            }
            var relation = new LinkedHashMap<String, String>();
            for (String field : RELATION_FIELDS) {
                relation.put(field, GenieDrawMcpServer.requiredText(fields, field));
            }
            String source = GenieDrawMcpServer.optionalHttpsUrl(fields, "sourceUrl");
            if (source != null) relation.put("sourceUrl", source);
            var pair = List.of(relation.get("fromConceptId"), relation.get("toConceptId"));
            if (pair.getFirst().equals(pair.getLast())) throw new IllegalArgumentException("관계의 양끝은 서로 다른 개념이어야 합니다.");
            var previous = relationsByEndpoints.putIfAbsent(pair, relation);
            if (previous != null && !previous.equals(relation)) {
                throw new IllegalArgumentException("같은 방향의 관계에 서로 다른 설명이나 출처가 있습니다: " + pair);
            }
        }

        if (!(args.getOrDefault("notionUrls", Map.of()) instanceof Map<?, ?> rawUrls)) {
            throw new IllegalArgumentException("notionUrls에는 개념 ID와 HTTPS 주소를 입력해 주세요.");
        }
        var urls = new LinkedHashMap<String, String>();
        for (Object key : rawUrls.keySet()) {
            if (!(key instanceof String id) || !pathsByConcept.containsKey(id)) {
                throw new IllegalArgumentException("notionUrls의 개념 ID가 paths에 없습니다: " + key);
            }
            urls.put(id, GenieDrawMcpServer.optionalHttpsUrl(rawUrls, id));
        }
        return new GenieDrawBatchRequest(drawingId, new ArrayList<>(pathsByConcept.values()),
                new ArrayList<>(relationsByEndpoints.values()), urls);
    }
}
