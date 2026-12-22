package com.hungersmplink.common.api;

/** A code to enter on the website, which {@code url} opens with the code filled in. */
public record LinkCode(String code, String url, long expiresSeconds) {}
