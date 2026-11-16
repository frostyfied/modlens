package com.modlens.core.profiler.model;

import java.util.Objects;

/**
 * Identifier reference for a JVM method execution frame.
 *
 * @param className  fully-qualified class name (e.g. "net.minecraft.world.level.Level")
 * @param methodName method name (e.g. "tickBlockEntities")
 * @param descriptor bytecode descriptor or signature
 * @param lineNumber line number if available (-1 if unknown or native)
 */
public record MethodRef(String className, String methodName, String descriptor, int lineNumber) {

    public MethodRef {
        Objects.requireNonNull(className, "className cannot be null");
        Objects.requireNonNull(methodName, "methodName cannot be null");
        if (descriptor == null) descriptor = "()V";
    }

    public String toSimpleString() {
        String simpleClassName = className.contains(".")
                ? className.substring(className.lastIndexOf('.') + 1)
                : className;
        return simpleClassName + "." + methodName + "()";
    }
}
