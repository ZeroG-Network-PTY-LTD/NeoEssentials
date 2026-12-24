package com.zerog.neoessentials.shop.dashboard;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpPrincipal;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** One HTTP request and its answer, without a server, for testing request handlers. */
final class FakeExchange extends HttpExchange {
    private final String method;
    private final URI uri;
    private final Headers requestHeaders = new Headers();
    private final Headers responseHeaders = new Headers();
    private final Map<String, Object> attributes = new HashMap<>();
    private InputStream body;
    private final ByteArrayOutputStream response = new ByteArrayOutputStream();
    private int status = -1;

    FakeExchange(String method, String path, String body) {
        this.method = method;
        this.uri = URI.create(path);
        this.body = new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    /** As the dashboard's login check leaves it. */
    FakeExchange loggedInAs(String user, boolean admin) {
        attributes.put("auth-username", user);
        attributes.put("auth-admin", admin);
        return this;
    }

    int status() { return status; }
    String answer() { return response.toString(StandardCharsets.UTF_8); }

    @Override public Headers getRequestHeaders() { return requestHeaders; }
    @Override public Headers getResponseHeaders() { return responseHeaders; }
    @Override public URI getRequestURI() { return uri; }
    @Override public String getRequestMethod() { return method; }
    @Override public HttpContext getHttpContext() { return null; }
    @Override public void close() { }
    @Override public InputStream getRequestBody() { return body; }
    @Override public OutputStream getResponseBody() { return response; }

    @Override public void sendResponseHeaders(int code, long length) {
        if (status != -1) throw new IllegalStateException("answered twice");
        status = code;
    }

    @Override public InetSocketAddress getRemoteAddress() { return new InetSocketAddress("127.0.0.1", 50000); }
    @Override public int getResponseCode() { return status; }
    @Override public InetSocketAddress getLocalAddress() { return new InetSocketAddress("127.0.0.1", 25690); }
    @Override public String getProtocol() { return "HTTP/1.1"; }
    @Override public Object getAttribute(String name) { return attributes.get(name); }
    @Override public void setAttribute(String name, Object value) { attributes.put(name, value); }

    @Override public void setStreams(InputStream in, OutputStream out) {
        if (in != null) body = in;
    }

    @Override public HttpPrincipal getPrincipal() { return null; }
}
