package net.zakkak.morning.render;

/** A footer line and its tone; {@code md} prints only the text. */
public record Line(String text, Tone tone) {
    public Line {
        text = text == null ? "" : text;
        tone = tone == null ? Tone.DEFAULT : tone;
    }

    public static Line of(String text) {
        return new Line(text, Tone.DEFAULT);
    }
}
