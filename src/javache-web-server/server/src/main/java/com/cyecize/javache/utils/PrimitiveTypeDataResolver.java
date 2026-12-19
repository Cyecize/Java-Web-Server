package com.cyecize.javache.utils;

import java.util.function.Supplier;

public class PrimitiveTypeDataResolver {

    private static final String CANNOT_CONVERT_PARAMETER_FORMAT = "Cannot convert \"%s\" into %s type.";

    public Object resolve(Class<?> primitiveType, String data) {
        if (primitiveType == byte.class || primitiveType == Byte.class) {
            return tryParse(primitiveType, data, () -> Byte.parseByte(data));
        }
        if (primitiveType == short.class || primitiveType == Short.class) {
            return tryParse(primitiveType, data, () -> Short.parseShort(data));
        }
        if (primitiveType == int.class || primitiveType == Integer.class) {
            return tryParse(primitiveType, data, () -> Integer.parseInt(data));
        }
        if (primitiveType == long.class || primitiveType == Long.class) {
            return tryParse(primitiveType, data, () -> Long.parseLong(data));
        }
        if (primitiveType == float.class || primitiveType == Float.class) {
            return tryParse(primitiveType, data, () -> Float.parseFloat(data));
        }
        if (primitiveType == double.class || primitiveType == Double.class) {
            return tryParse(primitiveType, data, () -> Double.parseDouble(data));
        }
        if (primitiveType == boolean.class || primitiveType == Boolean.class) {
            return tryParse(primitiveType, data, () -> Boolean.parseBoolean(data));
        }
        if (primitiveType == char.class || primitiveType == Character.class) {
            return tryParse(primitiveType, data, () -> data.charAt(0));
        }
        if (primitiveType == String.class) {
            return data;
        }

        return null;
    }

    private static Object tryParse(Class<?> type, String data, Supplier<Object> function) {
        try {
            return function.get();
        } catch (Exception ex) {
            throw new IllegalArgumentException(String.format(
                    CANNOT_CONVERT_PARAMETER_FORMAT, data, type.getName()
            ));
        }
    }
}
