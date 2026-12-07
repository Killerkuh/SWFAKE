/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.bausystem.config.legacy;

import de.steamwar.result.Result;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Minimal reader for the legacy YAPION format, only used to migrate old data.
 * <p>
 * The result is built from plain java objects:
 * <ul>
 *     <li>YAPION objects {@code {key(value)}} become a {@link LinkedHashMap} of String to value</li>
 *     <li>YAPION arrays {@code [a,b]} become a {@link List}</li>
 *     <li>YAPION maps {@code <(a):(b)>} become a {@link YapionMap}</li>
 *     <li>YAPION values {@code (value)} become null, Boolean, Number or String</li>
 * </ul>
 */
@Deprecated
public class YapionReader {

    private static final Pattern INTEGER = Pattern.compile("[-+]?\\d+");
    private static final Pattern DECIMAL = Pattern.compile("[-+]?(\\d+\\.\\d*|\\.\\d+|\\d+)([eE][-+]?\\d+)?");

    public record YapionMap(Map<Object, Object> entries) {
    }

    public static Map<String, Object> parse(String yapion) {
        YapionReader reader = new YapionReader(yapion);
        reader.skipWhitespace();
        Map<String, Object> result = reader.readObject();
        reader.skipWhitespace();
        if (reader.index != yapion.length()) {
            throw reader.error("Unexpected trailing content");
        }
        return result;
    }

    public static double getDouble(Map<?, ?> object, String key, double defaultValue) {
        return object.get(key) instanceof Number value ? value.doubleValue() : defaultValue;
    }

    public static int getInt(Map<?, ?> object, String key, int defaultValue) {
        return object.get(key) instanceof Number value ? value.intValue() : defaultValue;
    }

    public static boolean getBoolean(Map<?, ?> object, String key, boolean defaultValue) {
        return object.get(key) instanceof Boolean value ? value : defaultValue;
    }

    public static String getString(Map<?, ?> object, String key, String defaultValue) {
        return object.get(key) instanceof String value ? value : defaultValue;
    }

    /**
     * @return the entries of the array that are YAPION objects
     */
    public static List<Map<?, ?>> getObjects(Map<?, ?> object, String key) {
        List<Map<?, ?>> objects = new ArrayList<>();
        if (object.get(key) instanceof List<?> array) {
            array.forEach(o -> {
                if (o instanceof Map<?, ?> map) objects.add(map);
            });
        }
        return objects;
    }

    private final String input;
    private int index = 0;

    private YapionReader(String input) {
        this.input = input;
    }

    private Object readAny() {
        return switch (peek()) {
            case '{' -> readObject();
            case '[' -> readArray();
            case '<' -> readMap();
            case '(' -> readValue();
            default -> throw error("Expected '{', '[', '<' or '('");
        };
    }

    private Map<String, Object> readObject() {
        expect('{');
        Map<String, Object> object = new LinkedHashMap<>();
        while (true) {
            skipWhitespace();
            if (peek() == '}') {
                index++;
                return object;
            }
            StringBuilder key = new StringBuilder();
            while (true) {
                char c = peek();
                if (c == '(' || c == '{' || c == '[' || c == '<') break;
                if (c == '}') throw error("Key without value");
                key.append(readChar());
            }
            object.put(key.toString(), readAny());
        }
    }

    private List<Object> readArray() {
        expect('[');
        List<Object> array = new ArrayList<>();
        skipWhitespace();
        if (peek() == ']') {
            index++;
            return array;
        }
        while (true) {
            int start = index;
            skipWhitespace();
            char c = peek();
            if (c == '{' || c == '[' || c == '<' || c == '(') {
                array.add(readAny());
                skipWhitespace();
            } else {
                // Whitespace is part of plain values
                index = start;
                StringBuilder value = new StringBuilder();
                while (peek() != ',' && peek() != ']') {
                    value.append(readChar());
                }
                array.add(typed(value.toString()));
            }
            char separator = input.charAt(index++);
            if (separator == ']') return array;
            if (separator != ',') throw error("Expected ',' or ']'");
        }
    }

    private YapionMap readMap() {
        expect('<');
        Map<Object, Object> map = new LinkedHashMap<>();
        while (true) {
            skipWhitespace();
            if (peek() == '>') {
                index++;
                return new YapionMap(map);
            }
            Object key = readAny();
            skipWhitespace();
            expect(':');
            skipWhitespace();
            map.put(key, readAny());
        }
    }

    /**
     * YAPION does not escape parentheses in values, balanced parentheses are part of the value.
     * A backslash only escapes a backslash, a unicode sequence or a control character, otherwise it is kept.
     */
    private Object readValue() {
        expect('(');
        StringBuilder value = new StringBuilder();
        int depth = 0;
        while (true) {
            char c = peek();
            if (c == '\\') {
                value.append(readValueEscape());
                continue;
            }
            index++;
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                if (depth == 0) break;
                depth--;
            }
            value.append(c);
        }
        return typed(value.toString());
    }

    private String readValueEscape() {
        index++;
        if (index >= input.length()) return "\\";
        char escaped = input.charAt(index);
        switch (escaped) {
            case '\\', '(', ')':
                index++;
                return String.valueOf(escaped);
            case 'n':
                index++;
                return "\n";
            case 't':
                index++;
                return "\t";
            case 'r':
                index++;
                return "\r";
            case 'u':
                if (index + 5 <= input.length() && input.substring(index + 1, index + 5).matches("[0-9a-fA-F]{4}")) {
                    char unicode = (char) Integer.parseInt(input.substring(index + 1, index + 5), 16);
                    index += 5;
                    return String.valueOf(unicode);
                }
                return "\\";
            default:
                return "\\";
        }
    }

    /**
     * Reads one character of a key or plain array value, resolving backslash escapes.
     * A backslash that does not escape anything is kept, as the old player config
     * collapsed escaped backslashes into a single one.
     */
    private char readChar() {
        char c = input.charAt(index++);
        if (c != '\\') return c;
        if (index >= input.length()) throw error("Unterminated escape");
        char escaped = input.charAt(index);
        switch (escaped) {
            case 'n':
                index++;
                return '\n';
            case 't':
                index++;
                return '\t';
            case 'r':
                index++;
                return '\r';
            case 'u':
                if (index + 5 <= input.length() && input.substring(index + 1, index + 5).matches("[0-9a-fA-F]{4}")) {
                    char unicode = (char) Integer.parseInt(input.substring(index + 1, index + 5), 16);
                    index += 5;
                    return unicode;
                }
                return '\\';
            case '\\', ',', ' ', '(', ')', '{', '}', '[', ']', '<', '>', '"', ':', '@':
                index++;
                return escaped;
            default:
                return '\\';
        }
    }

    private static Object typed(String value) {
        if (value.equals("null")) return null;
        if (value.equals("true")) return true;
        if (value.equals("false")) return false;
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        // Not a number, or out of range for its type: keep it as a String
        return Result.catching(NumberFormatException.class, () -> number(value)).toOptional().orElse(value);
    }

    /** {@code null} if the value is not written as a number. */
    private static Object number(String value) {
        if (INTEGER.matcher(value).matches()) {
            long l = Long.parseLong(value);
            if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) return (int) l;
            return l;
        }
        if (value.length() > 1) {
            String number = value.substring(0, value.length() - 1);
            switch (value.charAt(value.length() - 1)) {
                case 'L':
                    if (INTEGER.matcher(number).matches()) return Long.parseLong(number);
                    break;
                case 'S':
                    if (INTEGER.matcher(number).matches()) return Short.parseShort(number);
                    break;
                case 'B':
                    if (INTEGER.matcher(number).matches()) return Byte.parseByte(number);
                    break;
                case 'F':
                    if (DECIMAL.matcher(number).matches()) return Float.parseFloat(number);
                    break;
                case 'D':
                    if (DECIMAL.matcher(number).matches()) return Double.parseDouble(number);
                    break;
                default:
                    break;
            }
        }
        if (DECIMAL.matcher(value).matches()) return Double.parseDouble(value);
        return null;
    }

    private void skipWhitespace() {
        while (index < input.length() && Character.isWhitespace(input.charAt(index))) {
            index++;
        }
    }

    private char peek() {
        if (index >= input.length()) throw error("Unexpected end of input");
        return input.charAt(index);
    }

    private void expect(char c) {
        if (peek() != c) throw error("Expected '" + c + "'");
        index++;
    }

    private IllegalArgumentException error(String message) {
        return new IllegalArgumentException(message + " at index " + index);
    }
}
