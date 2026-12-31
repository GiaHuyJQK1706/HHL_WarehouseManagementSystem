package com.hhl.wms.service.mail;

/** Mail text/plain đã soạn xong, chưa gồm người gửi. */
public record Mail(String to, String subject, String body) {}
