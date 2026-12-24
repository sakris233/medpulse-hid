package com.bletyper.app.store;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure Java template catalog for built-in model essays and custom-template CRUD.
 */
public class TemplateCatalogLogic {
    public static final int EXPECTED_CATEGORY_COUNT = 5;
    public static final int EXPECTED_TEMPLATES_PER_CATEGORY = 6;
    public static final String DEFAULT_DEPARTMENT = "通用";

    public static final class BuiltInTemplate {
        public final String id;
        public final String category;
        public final String title;
        public final String content;
        public final int index;

        public BuiltInTemplate(String id, String category, String title, String content, int index) {
            this.id = id;
            this.category = category;
            this.title = title;
            this.content = content;
            this.index = index;
        }

        public String getId() {
            return id;
        }

        public String getCategory() {
            return category;
        }

        public String getTitle() {
            return title;
        }

        public String getContent() {
            return content;
        }

        public String getText() {
            return content;
        }

        public int getIndex() {
            return index;
        }
    }

    public static final class CustomTemplate {
        public String id;
        public String name;
        public String department;
        public String content;
        /** Legacy name used by the existing UI; kept in sync with {@link #content}. */
        public String format;
        public long createdAtMs;
        public long updatedAtMs;

        public CustomTemplate() {
            this.id = "";
            this.name = "";
            this.department = DEFAULT_DEPARTMENT;
            this.content = "";
            this.format = "";
            this.createdAtMs = 0L;
            this.updatedAtMs = 0L;
        }

        public CustomTemplate(String name, String content) {
            this(newCustomId(), name, DEFAULT_DEPARTMENT, content,
                    System.currentTimeMillis(), System.currentTimeMillis(), true);
        }

        public CustomTemplate(String id, String name, String department, String content,
                              long createdAtMs, long updatedAtMs, boolean validate) {
            this.id = id != null && !id.trim().isEmpty() ? id.trim() : newCustomId();
            this.name = name != null ? name : "";
            this.department = department != null ? department : "";
            this.content = content != null ? content : "";
            this.format = this.content;
            this.createdAtMs = Math.max(0L, createdAtMs);
            this.updatedAtMs = Math.max(this.createdAtMs, updatedAtMs);
            if (validate) {
                validateCreateFields(this.name, this.department, this.content);
            }
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getDepartment() {
            return department;
        }

        public String getContent() {
            return content;
        }

        public String getFormat() {
            return format;
        }

        public CustomTemplate copy() {
            return new CustomTemplate(id, name, department, content, createdAtMs, updatedAtMs, false);
        }

        /** Normalizes the legacy mirror field after direct UI edits. */
        public void syncLegacyFields() {
            if ((content == null || content.trim().isEmpty()) && format != null && !format.trim().isEmpty()) {
                content = format;
            }
            format = content != null ? content : "";
            if (department == null || department.trim().isEmpty()) {
                department = DEFAULT_DEPARTMENT;
            }
        }
    }

    private final LinkedHashMap<String, List<BuiltInTemplate>> builtInByCategory = new LinkedHashMap<>();
    private final LinkedHashMap<String, BuiltInTemplate> builtInById = new LinkedHashMap<>();
    private final LinkedHashMap<String, CustomTemplate> customById = new LinkedHashMap<>();

    public TemplateCatalogLogic() {
    }

    public TemplateCatalogLogic(String builtInJson) {
        loadBuiltInJson(builtInJson);
    }

    /** Parses and installs all built-in categories from {@code fanwen.json}. */
    public void loadBuiltInJson(String json) {
        List<BuiltInTemplate> templates = parseBuiltInTemplates(json);
        builtInByCategory.clear();
        builtInById.clear();
        for (BuiltInTemplate template : templates) {
            builtInByCategory.computeIfAbsent(template.category, key -> new ArrayList<>()).add(template);
            builtInById.put(template.id, template);
        }
    }

    public void loadBuiltInTemplates(String json) {
        loadBuiltInJson(json);
    }

    public static TemplateCatalogLogic fromBuiltInJson(String json) {
        return new TemplateCatalogLogic(json);
    }

    public static List<BuiltInTemplate> parseBuiltInTemplates(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("Built-in template JSON is empty");
        }
        Object parsed;
        try {
            parsed = StoreJson.parse(json);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid built-in template JSON: " + e.getMessage(), e);
        }
        Map<String, Object> root = StoreJson.asObject(parsed, "fanwen root");
        List<BuiltInTemplate> result = new ArrayList<>();
        for (Map.Entry<String, Object> categoryEntry : root.entrySet()) {
            String category = categoryEntry.getKey();
            if (category == null || category.trim().isEmpty()) {
                throw new IllegalArgumentException("Built-in template category must not be empty");
            }
            List<Object> essays = StoreJson.asArray(categoryEntry.getValue(), "category " + category);
            for (int i = 0; i < essays.size(); i++) {
                String location = "category " + category + "[" + i + "]";
                Map<String, Object> essay = StoreJson.asObject(essays.get(i), location);
                StoreJson.requireKeys(essay, location, "id", "病例", "title", "text", "content");
                String title = firstNonEmpty(
                        StoreJson.optionalString(essay, "病例", ""),
                        StoreJson.optionalString(essay, "title", ""));
                String content = firstNonEmpty(
                        StoreJson.optionalString(essay, "text", ""),
                        StoreJson.optionalString(essay, "content", ""));
                if (title.trim().isEmpty()) {
                    throw new IllegalArgumentException(location + " is missing a title");
                }
                if (content.trim().isEmpty()) {
                    throw new IllegalArgumentException(location + " is missing content");
                }
                String suppliedId = StoreJson.optionalString(essay, "id", "");
                String id = suppliedId.trim().isEmpty()
                        ? builtInId(category, i)
                        : suppliedId.trim();
                result.add(new BuiltInTemplate(id, category, title, content, i));
            }
        }
        if (result.isEmpty()) {
            throw new IllegalArgumentException("Built-in template JSON contains no templates");
        }
        return Collections.unmodifiableList(result);
    }

    public List<String> getBuiltInCategories() {
        return Collections.unmodifiableList(new ArrayList<>(builtInByCategory.keySet()));
    }

    public List<String> getAllCategories() {
        return getBuiltInCategories();
    }

    public List<String> getCategories() {
        return getBuiltInCategories();
    }

    public List<BuiltInTemplate> getBuiltInTemplates(String category) {
        List<BuiltInTemplate> templates = builtInByCategory.get(category);
        return templates == null ? Collections.emptyList() : Collections.unmodifiableList(templates);
    }

    public List<BuiltInTemplate> getTemplates(String category) {
        return getBuiltInTemplates(category);
    }

    public List<BuiltInTemplate> getAllBuiltInTemplates() {
        return Collections.unmodifiableList(new ArrayList<>(builtInById.values()));
    }

    public List<BuiltInTemplate> getAllTemplates() {
        return getAllBuiltInTemplates();
    }

    public BuiltInTemplate getBuiltInTemplate(String category, int index) {
        List<BuiltInTemplate> templates = builtInByCategory.get(category);
        if (templates == null || index < 0 || index >= templates.size()) {
            return null;
        }
        return templates.get(index);
    }

    public BuiltInTemplate getTemplateByCategoryAndIndex(String category, int index) {
        return getBuiltInTemplate(category, index);
    }

    public BuiltInTemplate getTemplate(String category, int index) {
        return getBuiltInTemplate(category, index);
    }

    public BuiltInTemplate getBuiltInTemplateById(String id) {
        return id == null ? null : builtInById.get(id);
    }

    public BuiltInTemplate getTemplateById(String id) {
        return getBuiltInTemplateById(id);
    }

    public CustomTemplate createCustomTemplate(String name, String department, String content, long nowMs) {
        validateCreateFields(name, department, content);
        long timestamp = Math.max(0L, nowMs);
        CustomTemplate template = new CustomTemplate(
                newCustomId(), name.trim(), department.trim(), content,
                timestamp, timestamp, false);
        customById.put(template.id, template);
        return template;
    }

    public CustomTemplate createCustomTemplate(String name, String department, String content) {
        return createCustomTemplate(name, department, content, System.currentTimeMillis());
    }

    public CustomTemplate createCustomTemplate(String name, String content) {
        return createCustomTemplate(name, DEFAULT_DEPARTMENT, content);
    }

    public CustomTemplate updateCustomTemplate(String id, String name, String department,
                                               String content, long nowMs) {
        CustomTemplate existing = customById.get(id);
        if (existing == null) {
            return null;
        }
        validateCreateFields(name, department, content);
        existing.name = name.trim();
        existing.department = department.trim();
        existing.content = content;
        existing.format = content;
        existing.updatedAtMs = Math.max(existing.createdAtMs, nowMs);
        return existing;
    }

    public CustomTemplate updateCustomTemplate(String id, String name, String department, String content) {
        return updateCustomTemplate(id, name, department, content, System.currentTimeMillis());
    }

    public boolean deleteCustomTemplate(String id) {
        return id != null && customById.remove(id) != null;
    }

    public List<CustomTemplate> getCustomTemplates() {
        List<CustomTemplate> result = new ArrayList<>(customById.size());
        for (CustomTemplate template : customById.values()) {
            result.add(template.copy());
        }
        return Collections.unmodifiableList(result);
    }

    public CustomTemplate getCustomTemplate(String id) {
        CustomTemplate template = id == null ? null : customById.get(id);
        return template == null ? null : template.copy();
    }

    public void replaceCustomTemplates(Collection<CustomTemplate> templates) {
        LinkedHashMap<String, CustomTemplate> replacement = new LinkedHashMap<>();
        if (templates != null) {
            for (CustomTemplate template : templates) {
                if (template == null) continue;
                template.syncLegacyFields();
                validatePersistedTemplate(template);
                String id = template.id == null || template.id.trim().isEmpty()
                        ? newCustomId() : template.id.trim();
                while (replacement.containsKey(id)) id = newCustomId();
                CustomTemplate copy = new CustomTemplate(id, template.name, template.department,
                        template.content, template.createdAtMs, template.updatedAtMs, false);
                replacement.put(id, copy);
            }
        }
        customById.clear();
        customById.putAll(replacement);
    }

    /** Serializes custom templates with both new and legacy fields so old clients can read them. */
    public static String encodeCustomTemplates(Collection<CustomTemplate> templates) {
        List<Object> array = new ArrayList<>();
        if (templates != null) {
            int fallback = 0;
            for (CustomTemplate template : templates) {
                if (template == null) continue;
                template.syncLegacyFields();
                validatePersistedTemplate(template);
                Map<String, Object> object = new LinkedHashMap<>();
                object.put("id", template.id != null && !template.id.trim().isEmpty()
                        ? template.id : "tpl_legacy_" + (++fallback));
                object.put("name", template.name);
                object.put("department", template.department);
                object.put("content", template.content);
                object.put("format", template.format);
                object.put("createdAtMs", template.createdAtMs);
                object.put("updatedAtMs", template.updatedAtMs);
                array.add(object);
            }
        }
        return StoreJson.stringify(array);
    }

    public static List<CustomTemplate> decodeCustomTemplates(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        Object parsed;
        try {
            parsed = StoreJson.parse(json);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid custom template JSON: " + e.getMessage(), e);
        }
        List<Object> array = StoreJson.asArray(parsed, "custom templates");
        List<CustomTemplate> result = new ArrayList<>();
        java.util.Set<String> usedIds = new java.util.HashSet<>();
        for (int i = 0; i < array.size(); i++) {
            String location = "customTemplates[" + i + "]";
            Map<String, Object> object = StoreJson.asObject(array.get(i), location);
            StoreJson.requireKeys(object, location,
                    "id", "name", "department", "content", "format", "createdAtMs", "updatedAtMs");
            String id = StoreJson.optionalString(object, "id", "");
            if (id.trim().isEmpty() || usedIds.contains(id.trim())) {
                int suffix = i + 1;
                id = "tpl_legacy_" + suffix;
                while (usedIds.contains(id)) id = "tpl_legacy_" + (++suffix);
            } else {
                id = id.trim();
            }
            usedIds.add(id);
            String name = StoreJson.requiredString(object, "name", location);
            String department = StoreJson.optionalString(object, "department", DEFAULT_DEPARTMENT);
            String content = StoreJson.optionalString(object, "content", "");
            String legacyFormat = StoreJson.optionalString(object, "format", "");
            if (content.trim().isEmpty()) content = legacyFormat;
            long created = StoreJson.optionalLong(object, "createdAtMs", 0L);
            long updated = StoreJson.optionalLong(object, "updatedAtMs", created);
            CustomTemplate template = new CustomTemplate(id, name, department, content, created, updated, false);
            validatePersistedTemplate(template);
            result.add(template);
        }
        return result;
    }

    public static void validateCreateFields(String name, String department, String content) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Template name must not be empty");
        }
        if (department == null || department.trim().isEmpty()) {
            throw new IllegalArgumentException("Template department must not be empty");
        }
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("Template content must not be empty");
        }
    }

    private static void validatePersistedTemplate(CustomTemplate template) {
        template.syncLegacyFields();
        if (template.name == null || template.name.trim().isEmpty()) {
            throw new IllegalArgumentException("Persisted custom template is missing a name");
        }
        if (template.content == null || template.content.trim().isEmpty()) {
            throw new IllegalArgumentException("Persisted custom template '" + template.name + "' is empty");
        }
        if (template.department == null || template.department.trim().isEmpty()) {
            template.department = DEFAULT_DEPARTMENT;
        }
    }

    private static String builtInId(String category, int index) {
        return "builtin:" + category + ":" + (index + 1);
    }

    private static String firstNonEmpty(String first, String second) {
        return first != null && !first.trim().isEmpty() ? first : (second != null ? second : "");
    }

    private static String newCustomId() {
        return "tpl_" + UUID.randomUUID().toString();
    }
}
