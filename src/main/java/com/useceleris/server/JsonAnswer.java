package com.useceleris.server;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the JSON answer of an HTTP publish. The JDK has no JSON library, and the package depends on
 * none. A number is a {@link BigDecimal}, an object a {@link Map} and an array a {@link List}.
 */
final class JsonAnswer {
  private static final Pattern NUMBER =
      Pattern.compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");

  private final String text;
  private int position;
  private int depth;

  private JsonAnswer(String text) {
    this.text = text;
  } // end constructor JsonAnswer

  /** Returns the members of the JSON object in the body, or no members when it is not one. */
  static Map<String, @Nullable Object> members(byte[] body) {
    JsonAnswer answer = new JsonAnswer(new String(body, StandardCharsets.UTF_8));

    try {
      answer.skipWhitespace();

      if (answer.next() == '{') {
        Map<String, @Nullable Object> members = answer.object();
        answer.skipWhitespace();

        if (answer.position == answer.text.length()) {
          return members;
        }
      }
    } catch (IllegalArgumentException notJson) {
      // An answer that is not JSON, such as the error page of a proxy, has no members.
    }

    return Map.of();
  } // end method members

  private @Nullable Object value() {
    skipWhitespace();

    return switch (next()) {
      case '{' -> object();
      case '[' -> array();
      case '"' -> string();
      case 't' -> literal("rue", true);
      case 'f' -> literal("alse", false);
      case 'n' -> literal("ull", null);
      default -> {
        position--;

        yield number();
      }
    };
  } // end method value

  private Map<String, @Nullable Object> object() {
    enter();
    Map<String, @Nullable Object> members = new HashMap<>();
    skipWhitespace();

    if (peek() == '}') {
      position++;
      depth--;

      return members;
    }

    while (true) {
      skipWhitespace();

      if (next() != '"') {
        throw notJson();
      }

      String key = string();
      skipWhitespace();

      if (next() != ':') {
        throw notJson();
      }

      // A repeated key keeps its last value, as JSON.parse does.
      members.put(key, value());
      skipWhitespace();
      char separator = next();

      if (separator == '}') {
        depth--;

        return members;
      }

      if (separator != ',') {
        throw notJson();
      }
    }
  } // end method object

  private List<@Nullable Object> array() {
    enter();
    List<@Nullable Object> elements = new ArrayList<>();
    skipWhitespace();

    if (peek() == ']') {
      position++;
      depth--;

      return elements;
    }

    while (true) {
      elements.add(value());
      skipWhitespace();
      char separator = next();

      if (separator == ']') {
        depth--;

        return elements;
      }

      if (separator != ',') {
        throw notJson();
      }
    }
  } // end method array

  /** Reads the rest of a string whose opening quote is read. */
  private String string() {
    StringBuilder value = new StringBuilder();

    while (true) {
      char character = next();

      if (character == '"') {
        return value.toString();
      }

      if (character < 0x20) {
        throw notJson();
      }

      if (character != '\\') {
        value.append(character);

        continue;
      }

      char escaped = next();

      switch (escaped) {
        case '"', '\\', '/' -> value.append(escaped);
        case 'b' -> value.append('\b');
        case 'f' -> value.append('\f');
        case 'n' -> value.append('\n');
        case 'r' -> value.append('\r');
        case 't' -> value.append('\t');
        case 'u' -> value.append(hexadecimalCharacter());
        default -> throw notJson();
      }
    }
  } // end method string

  private char hexadecimalCharacter() {
    if (position + 4 > text.length()) {
      throw notJson();
    }

    String digits = text.substring(position, position + 4);
    position += 4;

    if (!digits.matches("[0-9a-fA-F]{4}")) {
      throw notJson();
    }

    return (char) Integer.parseInt(digits, 16);
  } // end method hexadecimalCharacter

  private BigDecimal number() {
    Matcher number = NUMBER.matcher(text).region(position, text.length());

    if (!number.lookingAt()) {
      throw notJson();
    }

    position = number.end();

    // A NumberFormatException, for an exponent out of range, is an IllegalArgumentException.
    return new BigDecimal(number.group());
  } // end method number

  private void enter() {
    depth++;

    if (depth > Constants.MAXIMUM_JSON_DEPTH) {
      throw notJson();
    }
  } // end method enter

  private @Nullable Object literal(String rest, @Nullable Object value) {
    if (!text.startsWith(rest, position)) {
      throw notJson();
    }

    position += rest.length();

    return value;
  } // end method literal

  private void skipWhitespace() {
    while (position < text.length() && " \t\n\r".indexOf(text.charAt(position)) >= 0) {
      position++;
    }
  } // end method skipWhitespace

  private char peek() {
    if (position >= text.length()) {
      throw notJson();
    }

    return text.charAt(position);
  } // end method peek

  private char next() {
    char character = peek();
    position++;

    return character;
  } // end method next

  private static IllegalArgumentException notJson() {
    return new IllegalArgumentException("not JSON");
  } // end method notJson
} // end class JsonAnswer
