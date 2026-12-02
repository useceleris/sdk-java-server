package com.useceleris.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The JSON answers of an HTTP publish are read as JSON.parse reads them. */
class JsonAnswerTest {
  private static Map<String, Object> members(String text) {
    return JsonAnswer.members(text.getBytes(StandardCharsets.UTF_8));
  } // end method members

  @Test
  void readsTheMembersOfAnObject() {
    Map<String, Object> expected = new HashMap<>();
    expected.put("message", "a \"quoted\" \\ line\n\u00e9\ud83d\ude00/");
    expected.put("retry_after_seconds", new BigDecimal("3.0"));
    expected.put("nested", Map.of("list", List.of(true, false, new BigDecimal("-1.5e2"))));
    expected.put("empty", Arrays.asList(null, Map.of(), List.of()));
    expected.put("missing", null);

    assertEquals(
        expected,
        members(
            " {\"message\":\"a \\\"quoted\\\" \\\\ line\\n\\u00e9\\ud83d\\ude00\\/\","
                + " \"retry_after_seconds\" : 3.0, \"nested\":{\"list\":[true,false,-1.5e2]},"
                + "\"empty\":[null,{},[]],\"missing\":\"first\",\"missing\":null}\n"));
  } // end method readsTheMembersOfAnObject

  @Test
  void hasNoMembersForAnythingButOneJsonObject() {
    for (String text :
        List.of(
            "",
            "<html>Bad Gateway</html>",
            "[{\"message\":\"x\"}]",
            "\"message\"",
            "{\"message\":\"x\"} trailing",
            "{\"message\":\"x\",}",
            "{\"message\":'x'}",
            "{\"message\":\"x\"",
            "{\"message\":\"tab\there\"}",
            "{\"message\":01}",
            "{\"message\":\"\\x\"}",
            "{\"message\":tru}",
            "{\"message\":" + "[".repeat(70) + "]".repeat(70) + "}")) {
      assertEquals(Map.of(), members(text), text);
    }
  } // end method hasNoMembersForAnythingButOneJsonObject
} // end class JsonAnswerTest
