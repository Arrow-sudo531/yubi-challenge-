package com.yubi.bond.io;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.ByteBuffer;
import java.util.HexFormat;

/**
 * An input file read once: its name, strict UTF-8 text and SHA-256 of the exact bytes.
 * The hash goes into the output so every result names the exact inputs that produced it.
 *
 * @param name   file name only (no directory), so output does not depend on where files live
 * @param text   content, UTF-8 decoded (malformed UTF-8 is an error, not replaced); a leading BOM is removed
 * @param sha256 lower-case hex SHA-256 of the raw bytes
 */
public record InputFile(String name, String text, String sha256) {

    public static InputFile read(Path path) {
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            throw new InputFormatException("cannot read " + path + " (" + e.getClass().getSimpleName() + ")", e);
        }
        return of(path.getFileName().toString(), bytes);
    }

    public static InputFile of(String name, byte[] bytes) {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new InputFormatException(name + ": not valid UTF-8", e);
        }
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        return new InputFile(name, text, sha256(bytes));
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
    }
}
