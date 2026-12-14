package com.vietgo.chatbot;

import com.vietgo.domain.TicketType;

import java.io.Serializable;
import java.time.LocalDate;

/**
 * Ngu canh hoi thoai luu trong HttpSession: giup bot "nho" cau truoc.
 * Vi du: "Hà Nội đi Huế" -> bot hoi ngay -> khach tra loi "mai" -> bot ghep lai de tim chuyen;
 * sau do "còn xe khách thì sao?" -> doi loai ve, giu nguyen hanh trinh.
 */
public class ChatContext implements Serializable {

    public static final String SESSION_KEY = "VIETGO_CHAT_CTX";

    /** Dang thu thap thong tin cho tac vu tim chuyen (slot filling). */
    private boolean searching;
    private TicketType type;
    private Place from;
    private Place to;
    private LocalDate date;
    /** Slot ma bot vua hoi: "from", "to", "date" hoac null. */
    private String awaiting;
    private String lastIntent;
    private Integer passengers;
    /** Kieu sap xep / loc cua lan tim gan nhat: "price", "early", "late", "morning", "afternoon", "evening". */
    private String order;
    private int turns;

    public boolean isSearching() { return searching; }
    public void setSearching(boolean searching) { this.searching = searching; }
    public TicketType getType() { return type; }
    public void setType(TicketType type) { this.type = type; }
    public Place getFrom() { return from; }
    public void setFrom(Place from) { this.from = from; }
    public Place getTo() { return to; }
    public void setTo(Place to) { this.to = to; }
    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }
    public String getAwaiting() { return awaiting; }
    public void setAwaiting(String awaiting) { this.awaiting = awaiting; }
    public String getLastIntent() { return lastIntent; }
    public void setLastIntent(String lastIntent) { this.lastIntent = lastIntent; }
    public Integer getPassengers() { return passengers; }
    public void setPassengers(Integer passengers) { this.passengers = passengers; }
    public String getOrder() { return order; }
    public void setOrder(String order) { this.order = order; }
    public boolean hasRoute() { return from != null && to != null; }
    public int getTurns() { return turns; }
    public void nextTurn() { turns++; }

    public void resetSearch() {
        searching = false;
        type = null;
        from = null;
        to = null;
        date = null;
        awaiting = null;
        passengers = null;
        order = null;
    }
}
