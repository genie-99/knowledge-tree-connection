import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class GenieDrawBatch {
    static Map<String, Object> apply(List<Object> elements, List<List<Map<String, String>>> paths,
                                     List<Map<String, String>> relations, Map<String, String> notionUrls) {
        // 관계의 양끝이 이번 요청에서 처음 생길 수 있다. 모든 항목이 성공해야 원본에 반영한다.
        var staged = new ArrayList<>(elements);
        int pathsChanged = 0;
        for (var path : paths) {
            if (GenieDrawHierarchy.apply(staged, path)) pathsChanged++;
        }
        int linksChanged = GenieDrawHierarchy.applyConceptLinks(staged, notionUrls);
        int relationsChanged = 0;
        for (var relation : relations) {
            if (GenieDrawHierarchy.applyRelation(staged, relation.get("fromConceptId"), relation.get("toConceptId"),
                    relation.get("label"), relation.get("evidence"), relation.get("sourceUrl"))) {
                relationsChanged++;
            }
        }

        boolean changed = pathsChanged > 0 || linksChanged > 0 || relationsChanged > 0;
        if (changed) {
            elements.clear();
            elements.addAll(staged);
        }
        return Map.of("changed", changed, "pathsChanged", pathsChanged, "linksChanged", linksChanged,
                "relationsChanged", relationsChanged);
    }
}
