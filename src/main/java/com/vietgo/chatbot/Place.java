package com.vietgo.chatbot;

import java.io.Serializable;
import java.util.List;

/**
 * Mot dia danh ma khach co the nhac toi.
 * trainStation: ten ga trong he thong (null neu khong co ga tau); busCity: ten diem xe khach (null neu khong co).
 */
public record Place(String name, String trainStation, String busCity, List<String> aliases) implements Serializable {

    public boolean hasTrain() {
        return trainStation != null;
    }

    public boolean hasBus() {
        return busCity != null;
    }
}
