package com.reclizer.csgobox.box.text;

/**
 * One compiled line of examine text: the config author's string plus the
 * fully-resolved style it renders with. Built by {@link TextBlocksCore}
 * at load time; the client never re-resolves classes or overrides.
 *
 * @param text  raw display text (no placeholders in v1)
 * @param style compiled style (color/bold/italic/scale)
 */
public record TextLine(String text, TextStyle style) {

    public TextLine {
        if (text == null) {
            text = "";
        }
        if (style == null) {
            style = TextStyle.WHITE;
        }
    }
}
