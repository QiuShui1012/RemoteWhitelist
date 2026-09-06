package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.qiushui1012.mod.remotewhitelist.util.Uuids;

/**
 * Compiles the user-supplied whitelist "format" template into a walker that extracts
 * player identities from fetched JSON data.
 *
 * <p>The template is itself a JSON document (default:
 * {@code [{"name":"<name>","uuid":"<uuid>"}]}). Walking rules:</p>
 * <ul>
 *     <li>An <em>array</em> node walks the array at the same location in the data and
 *     starts a new record context for every element, applying the element template to
 *     it.</li>
 *     <li>An <em>object</em> node navigates: each template key is looked up in the
 *     current data object and the child template is applied to that value.</li>
 *     <li>A string node equal to {@code "<name>"} stores the current data string as the
 *     record's player name.</li>
 *     <li>A string node equal to {@code "<uuid>"} stores the current data string as the
 *     record's uuid.</li>
 * </ul>
 *
 * <p>Every name/uuid placeholder found inside one array element (or at the document
 * root when no array wraps the template) belongs to one record. A record is flushed
 * whenever its context ends or a second name is encountered. Uuids that cannot be
 * parsed are dropped from the record; the caller decides what to do with records that
 * still lack a uuid.</p>
 *
 * <p>Examples:</p>
 * <pre>
 * format  [{"name":"<name>","uuid":"<uuid>"}]
 * data    [{"name":"Alice","uuid":"3c8c..."}]
 * result  one record per root list element with both fields
 *
 * format  {"minecraft_ids":["<name>"]}
 * data    {"minecraft_ids":["Alice","Bob"]}
 * result  records "Alice" and "Bob" without uuid (resolved later against Mojang)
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
        return source;
    }

    /** Whether the template mentions {@code <uuid>} anywhere. */
    public boolean hasUuidPlaceholder() {
        return hasUuidPlaceholder;
    }

    /**
     * Compiles a format template. The template must be valid JSON and contain at least
     * one {@code <name>} placeholder; placeholders may only be the whole content of a
     * string value.
     *
     * @throws FormatException when the template is not usable
     */
    public static WhitelistFormat compile(String template) throws FormatException {
        Objects.requireNonNull(template, "template");
        final JsonElement parsed;
        try {
            parsed = JsonParser.parseString(template);
        } catch (JsonSyntaxException e) {
            throw new FormatException("Format is not valid JSON: " + e.getMessage(), e);
        }
        Cursor cursor = new Cursor();
        Node root = compileNode(parsed, cursor);
        if (cursor.names == 0) {
            throw new FormatException("Format must contain at least one <name> placeholder");
        }
        return new WhitelistFormat(template, root, cursor.uuids > 0);
    }

    /**
     * Walks {@code data} following this template and extracts the player records as raw
     * entries (a name and an optional uuid). Records whose name placeholder did not
     * resolve to a non-empty string are skipped.
     */
    public List<Entry> collectRaw(JsonElement data) {
        List<Entry> out = new ArrayList<>();
        RecordContext rootContext = new RecordContext(out);
        walk(root, data, rootContext);
        rootContext.flush();
        return out;
    }

    /** A raw record extracted from the data: a name plus the uuid the data provided. */
    public static final class Entry {
        private final String name;
        @Nullable
        private final UUID uuid;

        Entry(String name, @Nullable UUID uuid) {
            this.name = name;
            this.uuid = uuid;
        }

        public String name() {
            return name;
        }

        /** Null when the format did not request a uuid or the data did not provide one. */
        @Nullable
        public UUID uuid() {
            return uuid;
        }
    }

    private void walk(Node node, @Nullable JsonElement data, RecordContext context) {
        if (data == null || data.isJsonNull()) {
            return;
        }
        if (node instanceof ArrayNode arrayNode) {
            if (!data.isJsonArray()) {
                return;
            }
            for (JsonElement element : data.getAsJsonArray()) {
                RecordContext elementContext = new RecordContext(context.out);
                walk(arrayNode.element, element, elementContext);
                elementContext.flush();
            }
        } else if (node instanceof ObjectNode objectNode) {
            if (!data.isJsonObject()) {
                return;
            }
            JsonObject dataObject = data.getAsJsonObject();
            for (Node child : objectNode.children) {
                walk(child, dataObject.get(child.key), context);
            }
        } else if (node instanceof PlaceholderNode placeholder) {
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
            if (name == null || name.isBlank()) {
                return;
            }
            flush();
            pendingName = name;
        }

        void addUuid(String raw) {
            UUID uuid = tryParseUuid(raw);
            if (uuid != null) {
                pendingUuid = uuid;
            }
        }

        void flush() {
            if (pendingName != null) {
                out.add(new Entry(pendingName, pendingUuid));
            }
            pendingName = null;
            pendingUuid = null;
        }
    }

    private static UUID tryParseUuid(String raw) {
        return Uuids.tryParse(raw);
    }

    // ----- template node model -------------------------------------------------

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
            array.element = compileNode(templateArray.get(0), cursor);
            return array;
        }
        if (template.isJsonObject()) {
            ObjectNode object = new ObjectNode();
            JsonObject templateObject = template.getAsJsonObject();
            for (String key : templateObject.keySet()) {
                Node child = compileNode(templateObject.get(key), cursor);
                child.key = key;
                object.children.add(child);
            }
            return object;
        }
        if (template.isJsonPrimitive() && template.getAsJsonPrimitive().isString()) {
            String value = template.getAsString();
            if (NAME_PLACEHOLDER.equals(value)) {
                cursor.names++;
                return new PlaceholderNode(true);
            }
            if (UUID_PLACEHOLDER.equals(value)) {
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

    /** Thrown when a format template cannot be compiled. */
    public static final class FormatException extends Exception {
        public FormatException(String message) {
            super(message);
        }

        public FormatException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
