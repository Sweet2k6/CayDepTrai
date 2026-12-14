package com.vietgo.chatbot;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;

public interface ChatLogRepository extends JpaRepository<ChatLog, Long> {

    List<ChatLog> findTop200ByOrderByCreatedAtDesc();

    List<ChatLog> findTop200ByMatchedFalseOrderByCreatedAtDesc();

    long countByMatchedFalse();

    long countByMatchedFalseAndCreatedAtAfter(LocalDateTime after);

    /** Thong ke so cau hoi theo y dinh, nhieu nhat truoc. */
    @Query("select c.intent, count(c) from ChatLog c where c.intent is not null group by c.intent order by count(c) desc")
    List<Object[]> countByIntent();
}
