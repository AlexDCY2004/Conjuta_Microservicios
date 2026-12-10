package com.secureshop.orders.order;

import com.secureshop.orders.http.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;

record OrderRequestEvidence(String requestId, String clientIp, String userAgent) {
    static OrderRequestEvidence from(HttpServletRequest request) {
        String agent = request.getHeader(HttpHeaders.USER_AGENT);
        if (agent != null) {
            agent = agent.replace('\r', ' ').replace('\n', ' ');
            agent = agent.substring(0, agent.offsetByCodePoints(0, Math.min(agent.codePointCount(0, agent.length()), 255)));
        }
        return new OrderRequestEvidence(RequestIds.current(), request.getRemoteAddr(), agent);
    }
}
