package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.qiushui1012.mod.remotewhitelist.util.Uuids;
import org.jspecify.annotations.Nullable;

/**
 * 按 JSON 模板提取远程白名单。对象键指定字段位置，数组为每个元素建立独立的玩家记录。
 * {@code <name>} 和 {@code <uuid>} 在同一记录内可以按任意顺序出现。
 * 记录结束或再次出现玩家名时输出条目，由刷新任务决定是否需要解析缺失的 UUID。
 *
 * <p>示例：</p>
 * <pre>
 * format  [{"name":"&lt;name&gt;","uuid":"&lt;uuid&gt;"}]
 * data    [{"name":"foo","uuid":"3c8c9149-634b-4c20-9eac-5ea55d6e675f"}]
 * result  根列表每个元素对应一条含两个字段的记录
 *
 * format  {"minecraft_ids":["&lt;name&gt;"]}
 * data    {"minecraft_ids":["foo","bar"]}
 * result  得到 "foo" 和 "bar" 两条无 UUID 的记录（之后向 Mojang 解析）
 * </pre>
 */
final class WhitelistFormat {

    private static final String NAME_PLACEHOLDER = "<name>";
    private static final String UUID_PLACEHOLDER = "<uuid>";

    private final Node root;
    private final boolean hasUuidPlaceholder;

    private WhitelistFormat(Node root, boolean hasUuidPlaceholder) {
        this.root = root;
        this.hasUuidPlaceholder = hasUuidPlaceholder;
    }

    /** 模板中是否在任意位置提到了 {@code <uuid>}。 */
    boolean hasUuidPlaceholder() {
        return this.hasUuidPlaceholder;
    }

    /**
     * 编译格式模板。模板必须是合法 JSON，并且至少包含一个 {@code <name>} 占位符；
     * 占位符只能作为字符串值的全部内容出现。
     *
     * @throws FormatException 当模板不可用时
     */
    static WhitelistFormat compile(String template) throws FormatException {
        Objects.requireNonNull(template, "template");
        final JsonElement parsed;
        try {
            parsed = JsonParser.parseString(template);
        } catch (JsonParseException e) {
            throw new FormatException("Format is not valid JSON: " + e.getMessage(), e);
        }
        Cursor cursor = new Cursor();
        Node root = WhitelistFormat.compileNode(parsed, cursor);
        if (cursor.names == 0) {
            throw new FormatException("Format must contain at least one <name> placeholder");
        }
        return new WhitelistFormat(root, cursor.uuids > 0);
    }

    /**
     * 按模板遍历 {@code data}，把提取到的玩家记录作为原始条目（名字与可选 UUID）
     * 返回。name 占位符未解析出非空字符串的记录会被跳过。
     */
    List<Entry> collectRaw(JsonElement data) {
        List<Entry> out = new ArrayList<>();
        RecordContext rootContext = new RecordContext(out);
        this.walk(this.root, data, rootContext);
        rootContext.flush();
        return out;
    }

    /** 从数据中提取出的原始记录：一个名字，外加数据里提供的 UUID。 */
    static final class Entry {
        private final String name;
        @Nullable
        private final UUID uuid;

        Entry(String name, @Nullable UUID uuid) {
            this.name = name;
            this.uuid = uuid;
        }

        /** 返回记录中的玩家名字。 */
        String name() {
            return this.name;
        }

        /** 当格式未要求 UUID 或数据未提供 uuid 时为 null。 */
        @Nullable
        UUID uuid() {
            return this.uuid;
        }
    }

    private void walk(Node node, @Nullable JsonElement data, RecordContext context) {
        if (data == null || data.isJsonNull()) {
            return;
        }
        if (node instanceof ArrayNode) {
            ArrayNode arrayNode = (ArrayNode) node;
            if (!data.isJsonArray()) {
                return;
            }
            for (JsonElement element : data.getAsJsonArray()) {
                RecordContext elementContext = new RecordContext(context.out);
                this.walk(arrayNode.element, element, elementContext);
                elementContext.flush();
            }
        } else if (node instanceof ObjectNode) {
            ObjectNode objectNode = (ObjectNode) node;
            if (!data.isJsonObject()) {
                return;
            }
            JsonObject dataObject = data.getAsJsonObject();
            for (Map.Entry<String, Node> child : objectNode.children.entrySet()) {
                this.walk(child.getValue(), dataObject.get(child.getKey()), context);
            }
        } else if (node instanceof PlaceholderNode) {
            PlaceholderNode placeholder = (PlaceholderNode) node;
            if (!data.isJsonPrimitive() || !data.getAsJsonPrimitive().isString()) {
                return;
            }
            String value = data.getAsString();
            if (placeholder.name) {
                context.addName(value);
            } else {
                context.addUuid(value);
            }
        }
    }

    private static final class RecordContext {
        private final List<Entry> out;
        @Nullable
        private String pendingName;
        @Nullable
        private UUID pendingUuid;

        RecordContext(List<Entry> out) {
            this.out = out;
        }

        void addName(String name) {
            if (name.trim().isEmpty()) {
                return;
            }
            if (this.pendingName != null) {
                this.flush();
            }
            this.pendingName = name;
        }

        void addUuid(String raw) {
            UUID uuid = Uuids.tryParse(raw);
            if (uuid != null) {
                this.pendingUuid = uuid;
            }
        }

        void flush() {
            if (this.pendingName != null) {
                this.out.add(new Entry(this.pendingName, this.pendingUuid));
            }
            this.pendingName = null;
            this.pendingUuid = null;
        }
    }

    /** 模板节点只保存解析规则，玩家数据由每次遍历的记录上下文持有。 */
    private interface Node {
    }

    private static final class ArrayNode implements Node {
        private final Node element;

        ArrayNode(Node element) {
            this.element = element;
        }
    }

    private static final class ObjectNode implements Node {
        private final Map<String, Node> children = new LinkedHashMap<>();
    }

    private static final class PlaceholderNode implements Node {
        private final boolean name;

        PlaceholderNode(boolean name) {
            this.name = name;
        }
    }

    private static Node compileNode(JsonElement template, Cursor cursor) throws FormatException {
        if (template.isJsonArray()) {
            JsonArray templateArray = template.getAsJsonArray();
            if (templateArray.size() != 1) {
                throw new FormatException("Each array in the format must contain exactly one element template, found "
                    + templateArray.size());
            }
            Node element = WhitelistFormat.compileNode(templateArray.get(0), cursor);
            return new ArrayNode(element);
        }
        if (template.isJsonObject()) {
            ObjectNode object = new ObjectNode();
            JsonObject templateObject = template.getAsJsonObject();
            // 旧版 Gson 只提供 entrySet()，没有 keySet()。
            for (Map.Entry<String, JsonElement> entry : templateObject.entrySet()) {
                Node child = WhitelistFormat.compileNode(entry.getValue(), cursor);
                object.children.put(entry.getKey(), child);
            }
            return object;
        }
        if (template.isJsonPrimitive() && template.getAsJsonPrimitive().isString()) {
            String value = template.getAsString();
            if (WhitelistFormat.NAME_PLACEHOLDER.equals(value)) {
                cursor.names++;
                return new PlaceholderNode(true);
            }
            if (WhitelistFormat.UUID_PLACEHOLDER.equals(value)) {
                cursor.uuids++;
                return new PlaceholderNode(false);
            }
            throw new FormatException(
                "String in the format must be exactly \"<name>\" or \"<uuid>\", found: " + value);
        }
        throw new FormatException("Format may only contain JSON objects, arrays and \"<name>\"/\"<uuid>\" strings");
    }

    private static final class Cursor {
        int names;
        int uuids;
    }

    /** 格式模板无法编译时抛出。 */
    static final class FormatException extends Exception {
        FormatException(String message) {
            super(message);
        }

        FormatException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
