package com.vietgo.strategy;

import com.vietgo.domain.TicketType;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Bo chon chien luoc: Spring tu tiem moi bean implements TicketStrategy,
 * registry danh chi muc theo TicketType de BookingService tra cuu O(1).
 */
@Component
public class TicketStrategyRegistry {

    private final Map<TicketType, TicketStrategy> strategies = new EnumMap<>(TicketType.class);

    public TicketStrategyRegistry(List<TicketStrategy> all) {
        for (TicketStrategy s : all) {
            TicketStrategy old = strategies.put(s.type(), s);
            if (old != null) {
                throw new IllegalStateException("Trùng chiến lược cho loại vé " + s.type());
            }
        }
    }

    public TicketStrategy of(TicketType type) {
        TicketStrategy s = strategies.get(type);
        if (s == null) {
            throw new IllegalArgumentException("Chưa hỗ trợ loại vé " + type);
        }
        return s;
    }

    public Collection<TicketStrategy> all() {
        return strategies.values();
    }
}
