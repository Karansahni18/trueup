package com.karan.trueup.auth.support;

import jakarta.servlet.http.HttpServletRequest;

/** Where a request came from, kept with sessions and the security log so people can recognise their devices. */
public record ClientInfo(String ip, String userAgent) {

    private static final int MAX_USER_AGENT = 300;

    public static ClientInfo from(HttpServletRequest request) {
        // getRemoteAddr is the real client only if the server is told which proxy to trust
        // (server.forward-headers-strategy). It is never read from a header here.
        String agent = request.getHeader("User-Agent");
        if (agent != null) {
            agent = agent.replaceAll("\\p{Cntrl}", " ").trim();
            if (agent.length() > MAX_USER_AGENT) {
                agent = agent.substring(0, MAX_USER_AGENT);
            }
        }
        return new ClientInfo(request.getRemoteAddr(), agent);
    }

    public static ClientInfo unknown() {
        return new ClientInfo(null, null);
    }
}
