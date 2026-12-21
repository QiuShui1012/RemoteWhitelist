package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.qiushui1012.mod.remotewhitelist.util.Uuids;

/**
 * 把用户配置的“格式”模板编译成一个遍历器，用于从拉取到的 JSON 数据中提取玩家身份。
 *
 * <p>模板本身也是一个 JSON 文档（默认：
 * {@code [{"name":"<name>","uuid":"<uuid>"}]}）。遍历规则：</p>
 * <ul>
 *     <li><em>数组</em>节点遍历数据中对应位置的数组，为每个元素开启一个新的记录
 *     上下文，并把元素模板套用到该元素上。</li>
 *     <li><em>对象</em>节点负责导航：模板中的每个键都在当前数据对象里查找，再把
 *     子模板套用到对应的值上。</li>
 *     <li>字符串节点等于 {@code "<name>"} 时，把当前数据字符串存为记录中的玩家名。</li>
 *     <li>字符串节点等于 {@code "<uuid>"} 时，把当前数据字符串存为记录中的 uuid。</li>
 * </ul>
 *
 * <p>同一个数组元素（若模板顶层没有数组包裹则为文档根）内出现的每个 name/uuid
 * 占位符都属于同一条记录。每当记录上下文结束或再次遇到 name 时，该记录被输出。
 * 无法解析的 uuid 会从记录中丢弃；是否保留仍缺 uuid 的记录由调用方决定。</p>
 *
 * <p>示例：</p>
 * <pre>
 * format  [{"name":"&lt;name&gt;","uuid":"&lt;uuid&gt;"}]
 * data    [{"name":"Alice","uuid":"3c8c..."}]
 * result  根列表每个元素对应一条含两个字段的记录
 *
 * format  {"minecraft_ids":["&lt;name&gt;"]}
 * data    {"minecraft_ids":["Alice","Bob"]}
 * result  得到 "Alice" 和 "Bob" 两条无 uuid 的记录（之后向 Mojang 解析）
 * </pre>
 */
public final class WhitelistFormat {

    private static final String NAME_PLACEHOLDER = "<name>";
    private static final String UUID_PLACEHOLDER = "<uuid>";

    private final String source;
    private final Node root;
    private final boolean hasUuidPlaceholder;

    private WhitelistFormat(String source, Node root, boolean hasUuidPlaceholder) {
        this.source = source;
        this.root = root;
        this.hasUuidPlaceholder = hasUuidPlaceholder;
    }

    public String source() {
        return this.source;
    }

    /** 模板中是否在任意位置提到了 {@code <uuid>}。 */
    public boolean hasUuidPlaceholder() {
        return this.hasUuidPlaceholder;
    }

    /**
     * 编译格式模板。模板必须是合法 JSON，并且至少包含一个 {@code <name>} 占位符；
     * 占位符只能作为字符串值的全部内容出现。
     *
     * @throws FormatException 当模板不可用时
     */
    public static WhitelistFormat compile(String template) throws FormatException {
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
        return new WhitelistFormat(template, root, cursor.uuids > 0);
    }

    /**
     * 按模板遍历 {@code data}，把提取到的玩家记录作为原始条目（名字与可选 uuid）
     * 返回。name 占位符未解析出非空字符串的记录会被跳过。
     */
    public List<Entry> collectRaw(JsonElement data) {
        List<Entry> out = new ArrayList<>();
        RecordContext rootContext = new RecordContext(out);
        this.walk(this.root, data, rootContext);
        rootContext.flush();
        return out;
    }

    /** 从数据中提取出的原始记录：一个名字，外加数据里提供的 uuid。 */
    public static final class Entry {
        private final String name;
        @Nullable
        private final UUID uuid;

        Entry(String name, @Nullable UUID uuid) {
            this.name = name;
            this.uuid = uuid;
        }

        public String name() {
            return this.name;
        }

        /** 当格式未要求 uuid 或数据未提供 uuid 时为 null。 */
        @Nullable
        public UUID uuid() {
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
            for (Node child : objectNode.children) {
                this.walk(child, dataObject.get(child.key), context);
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
            this.flush();
            this.pendingName = name;
        }

        void addUuid(String raw) {
            UUID uuid = WhitelistFormat.tryParseUuid(raw);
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

    private static UUID tryParseUuid(String raw) {
        return Uuids.tryParse(raw);
    }

    // ----- 模板节点模型 -------------------------------------------------

    private abstract static class Node {
        String key;
    }

    private static final class ArrayNode extends Node {
        Node element;
    }

    private static final class ObjectNode extends Node {
        final List<Node> children = new ArrayList<>();
    }

    private static final class PlaceholderNode extends Node {
        final boolean name;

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
            ArrayNode array = new ArrayNode();
            array.element = WhitelistFormat.compileNode(templateArray.get(0), cursor);
            return array;
        }
        if (template.isJsonObject()) {
            ObjectNode object = new ObjectNode();
            JsonObject templateObject = template.getAsJsonObject();
            // JsonObject.keySet() 直到 Gson 2.8.6 才有，而 1.14~1.16 带的是 2.8.0，
            // 因此这里统一走 entrySet()。
            for (Map.Entry<String, JsonElement> entry : templateObject.entrySet()) {
                Node child = WhitelistFormat.compileNode(entry.getValue(), cursor);
                child.key = entry.getKey();
                object.children.add(child);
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
    public static final class FormatException extends Exception {
        public FormatException(String message) {
            super(message);
        }

        public FormatException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
