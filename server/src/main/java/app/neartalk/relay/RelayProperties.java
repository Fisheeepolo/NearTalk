package app.neartalk.relay;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "neartalk")
public class RelayProperties {
    private boolean relayEnabled = true;
    private boolean translationEnabled = true;
    private int inviteTtlSec = 90;
    private int sessionMaxSec = 3600;
    private int idleTimeoutSec = 600;
    private int joinTimeoutSec = 5;
    private int roomRateLimitPerMin = 20;
    private int translationRateLimitPerMin = 60;
    private int samePhoneRateLimitPerMin = 30;
    private String translatorBaseUrl = "http://127.0.0.1:18100";
    private String translatorInternalToken = "";
    private int translatorTimeoutMs = 12000;
    private List<String> allowedOrigins = new ArrayList<>();

    public boolean isRelayEnabled() { return relayEnabled; }
    public void setRelayEnabled(boolean relayEnabled) { this.relayEnabled = relayEnabled; }

    public boolean isTranslationEnabled() { return translationEnabled; }
    public void setTranslationEnabled(boolean translationEnabled) { this.translationEnabled = translationEnabled; }

    public int getInviteTtlSec() { return inviteTtlSec; }
    public void setInviteTtlSec(int inviteTtlSec) { this.inviteTtlSec = inviteTtlSec; }

    public int getSessionMaxSec() { return sessionMaxSec; }
    public void setSessionMaxSec(int sessionMaxSec) { this.sessionMaxSec = sessionMaxSec; }

    public int getIdleTimeoutSec() { return idleTimeoutSec; }
    public void setIdleTimeoutSec(int idleTimeoutSec) { this.idleTimeoutSec = idleTimeoutSec; }

    public int getJoinTimeoutSec() { return joinTimeoutSec; }
    public void setJoinTimeoutSec(int joinTimeoutSec) { this.joinTimeoutSec = joinTimeoutSec; }

    public int getRoomRateLimitPerMin() { return roomRateLimitPerMin; }
    public void setRoomRateLimitPerMin(int roomRateLimitPerMin) { this.roomRateLimitPerMin = roomRateLimitPerMin; }

    public int getTranslationRateLimitPerMin() { return translationRateLimitPerMin; }
    public void setTranslationRateLimitPerMin(int translationRateLimitPerMin) { this.translationRateLimitPerMin = translationRateLimitPerMin; }

    public int getSamePhoneRateLimitPerMin() { return samePhoneRateLimitPerMin; }
    public void setSamePhoneRateLimitPerMin(int samePhoneRateLimitPerMin) { this.samePhoneRateLimitPerMin = samePhoneRateLimitPerMin; }

    public String getTranslatorBaseUrl() { return translatorBaseUrl; }
    public void setTranslatorBaseUrl(String translatorBaseUrl) { this.translatorBaseUrl = translatorBaseUrl; }

    public String getTranslatorInternalToken() { return translatorInternalToken; }
    public void setTranslatorInternalToken(String translatorInternalToken) { this.translatorInternalToken = translatorInternalToken; }

    public int getTranslatorTimeoutMs() { return translatorTimeoutMs; }
    public void setTranslatorTimeoutMs(int translatorTimeoutMs) { this.translatorTimeoutMs = translatorTimeoutMs; }

    public List<String> getAllowedOrigins() { return allowedOrigins; }
    public void setAllowedOrigins(List<String> allowedOrigins) { this.allowedOrigins = allowedOrigins; }
}
