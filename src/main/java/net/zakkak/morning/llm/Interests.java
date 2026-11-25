package net.zakkak.morning.llm;

import java.util.List;

/** A review-candidates section's interests, as given to the hint call. */
public record Interests(List<String> labels, List<String> paths, List<String> titleKeywords) {
}
