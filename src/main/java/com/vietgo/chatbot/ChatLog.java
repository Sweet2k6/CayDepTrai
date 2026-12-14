package com.vietgo.chatbot;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * Nhat ky hoi dap cua chatbot. Nhan vien xem cac cau "chua hieu" (matched = false)
 * de bo sung tu khoa / cau tra loi cho co so tri thuc.
 */
@Entity
@Table(name = "chat_logs", indexes = @Index(name = "ix_chat_created", columnList = "created_at"))
public class ChatLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_key", length = 64)
    private String sessionKey;

    @Column(name = "user_email", length = 120)
    private String userEmail;

    @Column(nullable = false, length = 500)
    private String question;

    @Column(length = 40)
    private String intent;

    @Column(nullable = false)
    private boolean matched;

    @Column(length = 1000)
    private String answer;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public String getSessionKey() { return sessionKey; }
    public void setSessionKey(String sessionKey) { this.sessionKey = sessionKey; }
    public String getUserEmail() { return userEmail; }
    public void setUserEmail(String userEmail) { this.userEmail = userEmail; }
    public String getQuestion() { return question; }
    public void setQuestion(String question) { this.question = question; }
    public String getIntent() { return intent; }
    public void setIntent(String intent) { this.intent = intent; }
    public boolean isMatched() { return matched; }
    public void setMatched(boolean matched) { this.matched = matched; }
    public String getAnswer() { return answer; }
    public void setAnswer(String answer) { this.answer = answer; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
