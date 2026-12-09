package de.augmentia.qoc.host.http.dto;

/** Tool card attached to a message (ported from the Quarkus host). */
public record ToolCardDto(String id, String name, String input, String result, boolean failed) {
}
