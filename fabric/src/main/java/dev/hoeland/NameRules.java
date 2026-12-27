package dev.hoeland;

/** Shared syntax check. Uniqueness and ownership are always checked by the server. */
public final class NameRules {
    private NameRules() {}

    static String normalize(String raw) {
        if (raw == null) return null;
        String name = raw.trim();
        int points = name.codePointCount(0, name.length());
        if (points < 1 || points > 12 || "取消".equals(name) || name.indexOf('§') >= 0) return null;
        for (int i = 0; i < name.length(); ) {
            int cp = name.codePointAt(i);
            if (Character.isISOControl(cp)) return null;
            if (cp != ' ' && cp != '_' && cp != '-' && !Character.isLetter(cp) && !Character.isDigit(cp)) return null;
            i += Character.charCount(cp);
        }
        return name;
    }

    public static String rejectName(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "名称不能为空。";
        String trimmed = raw.trim();
        if ("取消".equals(trimmed)) return "不能使用“取消”作为领地名称。";
        if (trimmed.indexOf('§') >= 0) return "名称不能包含格式符号。";
        int points = trimmed.codePointCount(0, trimmed.length());
        if (points < 1 || points > 12) return "名称需为 1 到 12 个字符。";
        if (normalize(trimmed) == null) return "名称只能使用文字、数字、空格、下划线和短横线。";
        return null;
    }
}
