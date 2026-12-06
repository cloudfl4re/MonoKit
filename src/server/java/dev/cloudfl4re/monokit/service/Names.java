package dev.cloudfl4re.monokit.service;

public final class Names {
    private Names() {}

    public static String validate(String value) {
        if (value == null) throw new IllegalArgumentException("invalid");
        String name = value.trim();
        if (name.isEmpty() || name.length() > 64 || name.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("invalid");
        return name;
    }
}
