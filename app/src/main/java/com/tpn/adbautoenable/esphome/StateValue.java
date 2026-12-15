package com.tpn.adbautoenable.esphome;

/** The value of one entity: missing, a flag, a number or a text. Missing is never a guess. */
public final class StateValue {
    private enum Type { MISSING, FLAG, NUMBER, TEXT }

    public static final StateValue MISSING = new StateValue(Type.MISSING, false, 0f, "");

    private final Type type;
    private final boolean flag;
    private final float number;
    private final String text;

    private StateValue(Type type, boolean flag, float number, String text) {
        this.type = type;
        this.flag = flag;
        this.number = number;
        this.text = text;
    }

    public static StateValue flag(boolean value) {
        return new StateValue(Type.FLAG, value, 0f, "");
    }

    public static StateValue number(float value) {
        return new StateValue(Type.NUMBER, false, value, "");
    }

    /** A null or empty text is missing. */
    public static StateValue text(String value) {
        if (value == null || value.isEmpty()) {
            return MISSING;
        }
        return new StateValue(Type.TEXT, false, 0f, value);
    }

    public boolean isMissing() {
        return type == Type.MISSING;
    }

    public boolean isFlag() {
        return type == Type.FLAG;
    }

    public boolean isNumber() {
        return type == Type.NUMBER;
    }

    public boolean isText() {
        return type == Type.TEXT;
    }

    public boolean flagValue() {
        return flag;
    }

    public float numberValue() {
        return number;
    }

    public String textValue() {
        return text;
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof StateValue)) {
            return false;
        }
        StateValue that = (StateValue) other;
        return type == that.type && flag == that.flag
                && Float.floatToIntBits(number) == Float.floatToIntBits(that.number)
                && text.equals(that.text);
    }

    @Override public int hashCode() {
        return type.hashCode() * 31 + (flag ? 1 : 0) + Float.floatToIntBits(number) + text.hashCode();
    }

    @Override public String toString() {
        switch (type) {
            case FLAG:
                return "flag(" + flag + ")";
            case NUMBER:
                return "number(" + number + ")";
            case TEXT:
                return "text(" + text + ")";
            default:
                return "missing";
        }
    }
}
