import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** 확정된 과목 → 대단원 → 개념 경로를 Excalidraw의 텍스트와 화살표로 반영한다. */
final class GenieDrawHierarchy {
    private static final String NODE_ID = "knowledgeTreeNodeId";
    private static final String NODE_TYPE = "knowledgeTreeNodeType";
    private static final String CONCEPT = "knowledgeTreeConceptId";
    private static final String RELATION = "knowledgeTreeRelationType";
    private static final String PARENT = "knowledgeTreeParentId";
    private static final String CHILD = "knowledgeTreeChildId";
    private static final String BRANCH = "parent-child";
    private static final String CONCEPT_RELATION = "concept-relation";
    private static final String FROM = "knowledgeTreeFromConceptId";
    private static final String TO = "knowledgeTreeToConceptId";
    private static final String EVIDENCE = "knowledgeTreeEvidence";
    private static final String RELATION_LABEL = "knowledgeTreeRelationLabel";
    private static final String INK = "#7048c4";
    private static final int LABEL_SIZE = 16;
    private static final int GAP = 100;

    private record Branch(String parent, String child) {}
    private record Box(double x, double y, double w, double h) {
        double cx() { return x + w / 2; }
        double cy() { return y + h / 2; }
        boolean near(Box other) {
            return x < other.x + other.w + 24 && x + w + 24 > other.x
                    && y < other.y + other.h + 24 && y + h + 24 > other.y;
        }
    }
    private record Port(double x, double y, double fx, double fy) {
        Map<String, Object> binding(Object id) {
            return Map.of("elementId", id, "fixedPoint", List.of(fx, fy), "mode", "orbit");
        }
    }

    // 호출자는 변경된 경우에만 그림을 저장한다. 모든 검사가 끝날 때까지 원래 요소는 건드리지 않는다.
    static boolean apply(List<Object> elements, List<Map<String, String>> path) {
        var staged = new ArrayList<>(elements);
        var nodes = new HashMap<String, Integer>();
        var branches = new HashMap<Branch, Integer>();
        var parentByChild = new HashMap<String, String>();
        var elementIds = new HashSet<String>();
        var occupied = new ArrayList<Box>();
        for (int i = 0; i < staged.size(); i++) {
            if (!(staged.get(i) instanceof Map<?, ?> e) || Boolean.TRUE.equals(e.get("isDeleted"))) continue;
            if (e.get("id") instanceof String eid && !elementIds.add(eid)) {
                throw new IllegalArgumentException("그림 요소 ID가 중복됩니다: " + eid);
            }
            if (e.get("x") instanceof Number && e.get("y") instanceof Number) occupied.add(box(e));
            if (!(e.get("customData") instanceof Map<?, ?> data)) continue;
            Object nodeId = data.get(NODE_ID), concept = data.get(CONCEPT);
            if (concept != null && nodeId != null && !concept.equals(nodeId)) {
                throw new IllegalArgumentException("한 요소의 분류 ID와 개념 ID가 다릅니다: " + concept);
            }
            if (nodeId == null) nodeId = concept;
            if (nodeId instanceof String id && nodes.putIfAbsent(id, i) != null) {
                throw new IllegalArgumentException("그림에 같은 분류 ID가 두 번 있습니다: " + id);
            }
            if (BRANCH.equals(data.get(RELATION))) {
                if (!"arrow".equals(e.get("type")) || !(data.get(PARENT) instanceof String p)
                        || !(data.get(CHILD) instanceof String c)) {
                    throw new IllegalArgumentException("분류 가지의 종류 또는 양끝 ID가 올바르지 않습니다.");
                }
                if (branches.putIfAbsent(new Branch(p, c), i) != null || parentByChild.putIfAbsent(c, p) != null) {
                    throw new IllegalArgumentException("그림에 부모 가지가 두 개 이상 있습니다: " + c);
                }
            }
        }

        boolean changed = false;
        for (int i = 0; i < path.size(); i++) {
            var part = path.get(i);
            String id = part.get("id"), type = part.get("type");
            Integer slot = nodes.get(id);
            if (slot == null) {
                Box placement = place(path, i, nodes, staged, occupied);
                nodes.put(id, staged.size());
                staged.add(text(part, placement));
                occupied.add(placement);
                changed = true;
                continue;
            }
            Map<String,Object> e = map(staged.get(slot)), data = map(e.get("customData"));
            if (!"text".equals(e.get("type")) || e.get("containerId") != null
                    || !(e.get("id") instanceof String eid) || eid.isBlank()
                    || (data.containsKey(NODE_TYPE) && !type.equals(data.get(NODE_TYPE)))
                    || (data.containsKey(CONCEPT) && !"개념".equals(type))) {
                throw new IllegalArgumentException("기존 요소와 분류 노드의 종류가 맞지 않습니다: " + id);
            }
            var tags = new LinkedHashMap<>(data);
            tags.putAll(tags(id, type));
            if (!tags.equals(data)) {
                e.put("customData", tags);
                staged.set(slot, e);
                changed = true;
            }
        }

        for (int i = 1; i < path.size(); i++) {
            String p = path.get(i - 1).get("id"), c = path.get(i).get("id");
            if (parentByChild.containsKey(c) && !p.equals(parentByChild.get(c))) {
                throw new IllegalArgumentException("그림에 다른 부모가 이미 연결되어 있습니다: " + c);
            }
            int from = nodes.get(p), to = nodes.get(c);
            var parent = map(staged.get(from)); var child = map(staged.get(to));
            var key = new Branch(p, c);
            Integer slot = branches.get(key);
            Map<String,Object> edge;
            if (slot == null) {
                edge = arrow(key, parent, child);
                staged.add(edge);
                changed = true;
            } else {
                edge = map(staged.get(slot));
                if (!(edge.get("id") instanceof String eid) || eid.isBlank()
                        || !parent.get("id").equals(map(edge.get("startBinding")).get("elementId"))
                        || !child.get("id").equals(map(edge.get("endBinding")).get("elementId"))) {
                    throw new IllegalArgumentException("기존 가지가 다른 그림 요소에 연결되어 있습니다: " + p + " → " + c);
                }
            }
            changed |= bindArrow(staged, from, edge.get("id"));
            changed |= bindArrow(staged, to, edge.get("id"));
        }
        return changed && commit(elements, staged);
    }

    // 경로 적용을 마친 개념에 링크를 설정한다. 요청에서 빠진 링크는 기존 값을 유지한다.
    static int applyConceptLinks(List<Object> elements, Map<String, String> notionUrls) {
        if (notionUrls.isEmpty()) return 0;
        var staged = new ArrayList<>(elements);
        var remaining = new HashSet<>(notionUrls.keySet());
        int changed = 0;
        for (int i = 0; i < elements.size(); i++) {
            if (!(elements.get(i) instanceof Map<?, ?> element) || Boolean.TRUE.equals(element.get("isDeleted"))
                    || !(element.get("customData") instanceof Map<?, ?> data)
                    || !(data.get(CONCEPT) instanceof String id) || !notionUrls.containsKey(id)) continue;
            if (!remaining.remove(id)) throw new IllegalArgumentException("그림에 같은 개념 ID가 두 번 있습니다: " + id);
            String url = notionUrls.get(id);
            if (url.equals(element.get("link"))) continue;
            var updated = map(element);
            updated.put("link", url);
            staged.set(i, updated);
            changed++;
        }
        if (!remaining.isEmpty()) throw new IllegalArgumentException("링크를 연결할 개념을 그림에서 찾을 수 없습니다.");
        if (changed > 0) commit(elements, staged);
        return changed;
    }

    private static boolean bindArrow(List<Object> staged, int index, Object arrowId) {
        var e = map(staged.get(index));
        List<?> bound = e.get("boundElements") instanceof List<?> list ? list : List.of();
        var reference = Map.of("id", arrowId, "type", "arrow");
        if (bound.contains(reference)) return false;
        var updated = new ArrayList<Object>(bound);
        updated.add(reference);
        e.put("boundElements", updated);
        staged.set(index, e);
        return true;
    }

    private static boolean commit(List<Object> elements, List<Object> staged) {
        boolean changed = staged.size() != elements.size();
        for (int i = 0; i < elements.size(); i++) {
            if (java.util.Objects.equals(staged.get(i), elements.get(i))) continue;
            var e = map(staged.get(i));
            e.put("version", e.get("version") instanceof Number n ? n.longValue() + 1 : 1);
            e.put("versionNonce", nonce());
            e.put("updated", System.currentTimeMillis());
            elements.set(i, e);
            changed = true;
        }
        elements.addAll(staged.subList(elements.size(), staged.size()));
        return changed;
    }

    private static Map<String,Object> map(Object value) {
        var copy = new LinkedHashMap<String,Object>();
        if (value instanceof Map<?,?> m) m.forEach((k,v) -> copy.put((String)k, v));
        return copy;
    }
    private static double number(Map<?,?> e, String key) {
        return e.get(key) instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : 0;
    }
    private static Box box(Map<?,?> e) {
        return new Box(number(e, "x"), number(e, "y"), number(e, "width"), number(e, "height"));
    }
    private static int font(String type) {
        return "과목".equals(type) ? 28 : "대단원".equals(type) ? 24 : 20;
    }
    private static double width(Map<String,String> part) {
        return font(part.get("type")) * (double) part.get("name").lines()
                .mapToInt(s -> Math.max(1, s.codePointCount(0,s.length()))).max().orElse(1);
    }
    private static Box place(List<Map<String,String>> path, int index, Map<String,Integer> nodes,
                             List<Object> elements, List<Box> occupied) {
        var part = path.get(index);
        double w = width(part), h = font(part.get("type")) * 1.25 * Math.max(1,part.get("name").lines().count());
        double x = occupied.stream().mapToDouble(b -> b.x + b.w).max().orElse(40 - GAP) + GAP;
        double y = 40;
        if (index > 0) {
            Box parent = box(map(elements.get(nodes.get(path.get(index - 1).get("id")))));
            x = parent.x + parent.w + GAP;
            y = parent.cy() - h / 2;
        } else {
            for (int j = 1; j < path.size(); j++) {
                Integer existing = nodes.get(path.get(j).get("id"));
                if (existing == null) continue;
                Box anchor = box(map(elements.get(existing)));
                x = anchor.x;
                for (int k = j - 1; k >= 0; k--) x -= width(path.get(k)) + GAP;
                y = anchor.cy() - h / 2;
                break;
            }
        }
        // 같은 부모의 다음 자식이나 원래 그림과 겹치면 빈 행으로 내린다.
        Box candidate = new Box(x,y,w,h);
        for (;;) {
            double next = candidate.y;
            for (Box b : occupied) if (candidate.near(b)) next = Math.max(next, b.y + b.h + 44);
            if (next == candidate.y) return candidate;
            candidate = new Box(x,next,w,h);
        }
    }

    private static int nonce() { return ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE); }
    private static Map<String,Object> common(String type, String color, Map<String,Object> tags) {
        var e = new LinkedHashMap<String,Object>();
        e.putAll(Map.of("type", type, "id", UUID.randomUUID().toString(), "angle", 0, "strokeColor", color,
                "backgroundColor", "transparent", "roughness", 0, "opacity", 100, "strokeWidth", 2,
                "strokeStyle", "solid", "fillStyle", "solid"));
        e.putAll(Map.of("seed", nonce(), "version", 1, "versionNonce", nonce(), "updated", System.currentTimeMillis(),
                "groupIds", List.of(), "boundElements", List.of(), "locked", false, "isDeleted", false, "customData", tags));
        return e;
    }
    private static Map<String,Object> tags(String id, String type) {
        return "개념".equals(type) ? Map.of(NODE_ID,id,NODE_TYPE,type,CONCEPT,id) : Map.of(NODE_ID,id,NODE_TYPE,type);
    }
    private static Map<String,Object> text(Map<String,String> part, Box pos) {
        String type = part.get("type"), name = part.get("name");
        var e = common("text", switch (type) {
            case "과목" -> "#1864ab"; case "대단원" -> "#087f5b"; default -> "#1e1e1e";
        }, tags(part.get("id"), type));
        e.putAll(Map.of("x",pos.x,"y",pos.y,"width",pos.w,"height",pos.h,"text",name,"originalText",name));
        e.putAll(Map.of("fontFamily",5,"fontSize",font(type),"lineHeight",1.25,
                "textAlign","left","verticalAlign","top","autoResize",true));
        return e;
    }

    private static Port port(Map<String,Object> element, Box other) {
        Box local = box(element);
        double a = number(element,"angle"), cos = Math.cos(a), sin = Math.sin(a);
        double dx = other.cx() - local.cx(), dy = other.cy() - local.cy();
        double localX = dx*cos + dy*sin, localY = -dx*sin + dy*cos;
        double fx = 0.5, fy = 0.5;
        if (Math.abs(localX) >= Math.abs(localY)) fx = localX >= 0 ? 1 : 0;
        else fy = localY >= 0 ? 1 : 0;
        double ox = (fx - 0.5)*local.w, oy = (fy - 0.5)*local.h;
        return new Port(local.cx()+ox*cos-oy*sin, local.cy()+ox*sin+oy*cos, fx, fy);
    }
    private static Map<String,Object> arrow(Branch key, Map<String,Object> parent, Map<String,Object> child) {
        var e = common("arrow", "#64748b", Map.of(RELATION,BRANCH,PARENT,key.parent,CHILD,key.child));
        Port start = port(parent,box(child)), end = port(child,box(parent));
        setArrowPath(e, parent, child, start, end, List.of());
        return e;
    }

    private record Point(double x, double y) {}

    // Excalidraw stores points relative to the start, but its width/height cover the entire route.
    private static void setArrowPath(Map<String,Object> e, Map<String,Object> from, Map<String,Object> to,
                                     Port start, Port end, List<Point> bends) {
        var points = new ArrayList<List<Double>>();
        points.add(List.of(0.0, 0.0));
        double minX = Math.min(start.x, end.x), maxX = Math.max(start.x, end.x);
        double minY = Math.min(start.y, end.y), maxY = Math.max(start.y, end.y);
        for (Point point : bends) {
            points.add(List.of(point.x - start.x, point.y - start.y));
            minX = Math.min(minX, point.x); maxX = Math.max(maxX, point.x);
            minY = Math.min(minY, point.y); maxY = Math.max(maxY, point.y);
        }
        points.add(List.of(end.x - start.x, end.y - start.y));
        e.putAll(Map.of("x",start.x,"y",start.y,"width",maxX-minX,"height",maxY-minY,
                "points",points, "endArrowhead","arrow","elbowed",false,
                "startBinding",start.binding(from.get("id")), "endBinding",end.binding(to.get("id"))));
        e.put("startArrowhead",null);
    }

    /** 서로 다른 기존 개념 두 개의 관계를 근거와 함께 반영한다. from → to 순서가 관계의 ID다. */
    static boolean applyRelation(List<Object> elements, String fromId, String toId,
                                 String label, String evidence, String sourceUrl) {
        if (fromId.equals(toId)) throw new IllegalArgumentException("서로 다른 두 개념을 선택해 주세요.");
        var staged = new ArrayList<>(elements);
        var liveIds = new HashMap<String,Integer>();
        int from = -1, to = -1, edgeSlot = -1;
        for (int i = 0; i < elements.size(); i++) {
            if (!(elements.get(i) instanceof Map<?,?> e) || Boolean.TRUE.equals(e.get("isDeleted"))) continue;
            if (e.get("id") instanceof String id && liveIds.putIfAbsent(id,i) != null) {
                throw new IllegalArgumentException("그림 요소 ID가 중복됩니다: " + id);
            }
            if (!(e.get("customData") instanceof Map<?,?> data)) continue;
            Object concept = data.get(CONCEPT);
            if (concept == null && "개념".equals(data.get(NODE_TYPE))) concept = data.get(NODE_ID);
            if (fromId.equals(concept) || toId.equals(concept)) {
                if (!"text".equals(e.get("type")) || e.get("containerId") != null
                        || !(e.get("id") instanceof String id) || id.isBlank()
                        || (data.get(NODE_ID) != null && !concept.equals(data.get(NODE_ID)))
                        || (data.get(NODE_TYPE) != null && !"개념".equals(data.get(NODE_TYPE)))) {
                    throw new IllegalArgumentException("독립된 개념 텍스트를 확인할 수 없습니다: " + concept);
                }
                if (fromId.equals(concept) ? from >= 0 : to >= 0) {
                    throw new IllegalArgumentException("그림에 같은 개념 ID가 두 번 있습니다: " + concept);
                }
                if (fromId.equals(concept)) from = i;
                else to = i;
            }
            if (CONCEPT_RELATION.equals(data.get(RELATION)) && fromId.equals(data.get(FROM)) && toId.equals(data.get(TO))) {
                if (edgeSlot >= 0 || !"arrow".equals(e.get("type")) || !(e.get("id") instanceof String id) || id.isBlank()) {
                    throw new IllegalArgumentException("개념 관계가 중복되었거나 화살표 ID가 올바르지 않습니다.");
                }
                edgeSlot = i;
            }
        }
        if (from < 0 || to < 0) {
            throw new IllegalArgumentException("그림에서 개념을 찾을 수 없습니다: " + (from < 0 ? fromId : toId));
        }
        var start = map(elements.get(from)); var end = map(elements.get(to));
        var caption = Caption.of(label);
        var edge = edgeSlot < 0 ? common("arrow", INK, Map.of()) : map(elements.get(edgeSlot));
        if (edgeSlot < 0) {
            relationPath(edge, start, end, caption);
            edge.put("strokeStyle","dashed");
            edgeSlot = staged.size();
            staged.add(edge);
        } else if (!start.get("id").equals(map(edge.get("startBinding")).get("elementId"))
                || !end.get("id").equals(map(edge.get("endBinding")).get("elementId"))) {
            throw new IllegalArgumentException("기존 관계선이 다른 그림 요소에 연결되어 있습니다.");
        }
        var data = map(edge.get("customData"));
        data.putAll(Map.of(RELATION, CONCEPT_RELATION, FROM, fromId, TO, toId, RELATION_LABEL, label, EVIDENCE, evidence));
        edge.put("customData", data);
        if (sourceUrl != null && !sourceUrl.isBlank()) edge.put("link", sourceUrl);

        String edgeId = (String) edge.get("id");
        int textSlot = -1;
        for (var entry : liveIds.entrySet()) {
            var e = (Map<?,?>) elements.get(entry.getValue());
            if (!edgeId.equals(e.get("containerId"))) continue;
            if (textSlot >= 0 || !"text".equals(e.get("type"))) {
                throw new IllegalArgumentException("관계선에 연결된 설명 텍스트를 하나로 정할 수 없습니다.");
            }
            textSlot = entry.getValue();
        }
        var text = textSlot < 0 ? common("text", INK, Map.of()) : map(elements.get(textSlot));
        var refs = new ArrayList<Object>();
        if (edge.get("boundElements") instanceof List<?> bound) {
            for (Object item : bound) {
                if (!(item instanceof Map<?,?> ref) || !"text".equals(ref.get("type"))) refs.add(item);
                else if (liveIds.containsKey(ref.get("id")) && !text.get("id").equals(ref.get("id"))) {
                    throw new IllegalArgumentException("관계선의 설명이 다른 텍스트를 가리킵니다.");
                }
            }
        }
        refs.add(Map.of("type","text","id",text.get("id")));
        edge.put("boundElements",refs);
        staged.set(edgeSlot, edge);
        if (textSlot < 0 || !label.equals(text.get("originalText"))) {
            setCaption(text, edge, caption, label);
            if (textSlot < 0) staged.add(text);
            else staged.set(textSlot,text);
        }
        bindArrow(staged, from, edgeId);
        bindArrow(staged, to, edgeId);
        return commit(elements, staged);
    }

    private static void relationPath(Map<String,Object> edge, Map<String,Object> start,
                                     Map<String,Object> end, Caption label) {
        Box a = box(start), b = box(end);
        // 형제 개념은 보통 세로로 쌓인다. 과목 가지가 들어오는 왼쪽을 비우고 오른쪽에 설명 자리를 둔다.
        boolean vertical = Math.abs(a.cy()-b.cy()) >= Math.abs(a.cx()-b.cx());
        Port p, q; Point bend1, bend2;
        if (vertical) {
            double lane = Math.max(a.x+a.w,b.x+b.w) + Math.max(88, label.width/0.7 + 20);
            if (a.cy() > b.cy()) lane += label.width + 44;
            p = port(start, new Box(lane,a.cy(),0,0)); q = port(end, new Box(lane,b.cy(),0,0));
            bend1 = new Point(lane,p.y); bend2 = new Point(lane,q.y);
        } else {
            double lane = Math.max(a.y+a.h,b.y+b.h) + label.height/2 + 50;
            if (a.cx() > b.cx()) lane += label.height + 40;
            p = port(start, new Box(a.cx(),lane,0,0)); q = port(end, new Box(b.cx(),lane,0,0));
            bend1 = new Point(p.x,lane); bend2 = new Point(q.x,lane);
        }
        setArrowPath(edge,start,end,p,q,List.of(bend1,bend2));
    }

    private record Caption(String text, double width, double height) {
        static Caption of(String original) {
            var visible = new StringBuilder();
            double current = 0, max = 0;
            int lines = 1;
            for (int cp : original.replace("\r\n","\n").replace('\r','\n').codePoints().toArray()) {
                double advance = LABEL_SIZE * (Character.isWhitespace(cp) ? 0.4 : cp < 128 ? 0.65 : 1.0);
                if (cp == '\n' || (current > 0 && current + advance > 280)) {
                    max = Math.max(max,current); current = 0; lines++; visible.append('\n');
                    if (cp == '\n') continue;
                }
                visible.appendCodePoint(cp);
                current += advance;
            }
            return new Caption(visible.toString(),Math.max(1,Math.ceil(Math.max(max,current))),20.0*lines);
        }
    }

    private static void setCaption(Map<String,Object> text, Map<String,Object> edge, Caption caption, String original) {
        // Excalidraw는 labelPosition을 선 전체 길이의 비율로 저장한다. 바깥 구간의 가운데를 택한다.
        if (!(edge.get("points") instanceof List<?> points) || points.size() < 2) {
            throw new IllegalArgumentException("관계선의 위치를 읽을 수 없습니다.");
        }
        var route = new ArrayList<Point>();
        double total = 0;
        for (Object value : points) {
            if (!(value instanceof List<?> pair) || pair.size()!=2 || !(pair.get(0) instanceof Number x)
                    || !(pair.get(1) instanceof Number y)) throw new IllegalArgumentException("관계선의 좌표가 올바르지 않습니다.");
            Point point = new Point(x.doubleValue(),y.doubleValue());
            if (!route.isEmpty()) total += length(route.getLast(),point);
            route.add(point);
        }
        double t = text.get("labelPosition") instanceof Number n ? Math.max(0,Math.min(1,n.doubleValue())) : 0.5;
        if (route.size()==4 && !text.containsKey("containerId") && total>0) {
            t = (length(route.get(0),route.get(1))+length(route.get(1),route.get(2))/2)/total;
        }
        double remaining = t * total;
        Point center = route.getLast();
        for (int i=1; i<route.size(); i++) {
            Point a=route.get(i-1), b=route.get(i);
            double distance=length(a,b);
            if (distance>0 && remaining<=distance) {
                center = new Point(a.x+(b.x-a.x)*remaining/distance, a.y+(b.y-a.y)*remaining/distance);
                break;
            }
            remaining -= distance;
        }
        text.putAll(Map.of("text",caption.text,"originalText",original, "width",caption.width,"height",caption.height,
                "x",number(edge,"x")+center.x-caption.width/2, "y",number(edge,"y")+center.y-caption.height/2));
        text.putAll(Map.of("containerId",edge.get("id"),"labelPosition",t,"fontFamily",5,"fontSize",LABEL_SIZE,
                "lineHeight",1.25,"textAlign","center","verticalAlign","middle","autoResize",true));
    }

    private static double length(Point a, Point b) {
        return Math.hypot(b.x-a.x,b.y-a.y);
    }
}
