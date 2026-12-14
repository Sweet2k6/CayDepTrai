package com.vietgo.chatbot;

import java.util.ArrayList;
import java.util.List;

/**
 * Cau tra loi tra ve cho giao dien chat (JSON).
 * text: van ban, ho tro **dam** va xuong dong; giao dien escape HTML truoc khi hien thi.
 */
public class ChatReply {

    /** The ket qua (chuyen tau/xe, don hang...) hien thi duoi cau tra loi. */
    public record Card(String title, String subtitle, String meta, String badge, String url) {
    }

    public record Link(String label, String url) {
    }

    private final String text;
    private String intent;
    private boolean matched = true;
    private final List<String> suggestions = new ArrayList<>();
    private final List<Link> links = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();

    public ChatReply(String text) {
        this.text = text;
    }

    public static ChatReply of(String text) {
        return new ChatReply(text);
    }

    public ChatReply suggest(String... s) {
        for (String x : s) if (!suggestions.contains(x)) suggestions.add(x);
        return this;
    }

    public ChatReply link(String label, String url) {
        links.add(new Link(label, url));
        return this;
    }

    public ChatReply card(Card c) {
        cards.add(c);
        return this;
    }

    public ChatReply intent(String id) {
        this.intent = id;
        return this;
    }

    public ChatReply unmatched() {
        this.matched = false;
        return this;
    }

    public String getText() { return text; }
    public String getIntent() { return intent; }
    public boolean isMatched() { return matched; }
    public List<String> getSuggestions() { return suggestions; }
    public List<Link> getLinks() { return links; }
    public List<Card> getCards() { return cards; }
}
