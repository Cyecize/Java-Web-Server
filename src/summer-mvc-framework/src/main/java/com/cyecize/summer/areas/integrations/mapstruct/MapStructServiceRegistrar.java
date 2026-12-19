package com.cyecize.summer.areas.integrations.mapstruct;

import com.cyecize.ioc.config.MagicConfiguration;
import com.cyecize.ioc.handlers.ServiceRegistrar;
import com.cyecize.ioc.handlers.ServiceRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * {@link ServiceRegistrar} imported by {@code @EnableMapStruct}.
 * <p>
 * Discovers MapStruct-generated {@code *Impl} classes across all MapStruct component models
 * ({@code default}, {@code jsr330}, {@code jakarta}, and {@code jakarta-cdi}). Because
 * {@code org.mapstruct.Mapper} has {@code RetentionPolicy.CLASS}, detection inspects both
 * runtime Jakarta/JSR-330 annotations on {@code *Impl} classes and the {@code Lorg/mapstruct/Mapper;}
 * bytecode descriptor on the corresponding interface/abstract base class.
 */
public class MapStructServiceRegistrar implements ServiceRegistrar {

    private static final byte[] MAPPER_DESCRIPTOR_BYTES = "Lorg/mapstruct/Mapper;".getBytes(StandardCharsets.US_ASCII);

    private static final String[] COMPONENT_ANNOTATION_NAMES = {
            "jakarta.inject.Singleton",
            "jakarta.inject.Named",
            "javax.inject.Singleton",
            "javax.inject.Named",
            "jakarta.enterprise.context.ApplicationScoped"
    };

    @Override
    public void registerServices(Set<Class<?>> scannedClasses, ServiceRegistry registry, MagicConfiguration configuration) {
        final ClassLoader classLoader = configuration.scanning().getClassLoader() != null
                ? configuration.scanning().getClassLoader()
                : Thread.currentThread().getContextClassLoader();

        final List<Class<? extends Annotation>> runtimeComponentAnnotations = loadOptionalAnnotations(classLoader);

        for (Class<?> candidate : scannedClasses) {
            if (candidate.isInterface()
                    || candidate.isAnnotation()
                    || candidate.isEnum()
                    || Modifier.isAbstract(candidate.getModifiers())) {
                continue;
            }
            if (!candidate.getName().endsWith("Impl")) {
                continue;
            }
            if (registry.containsServiceType(candidate)) {
                continue;
            }

            final Class<?> baseMapperType = findMatchingBaseType(candidate);
            if (baseMapperType == null) {
                continue;
            }

            if (hasAnyAnnotation(candidate, runtimeComponentAnnotations)
                    || hasMapStructMapperBytecodeAnnotation(baseMapperType, classLoader)) {
                registry.registerClass(candidate);
            }
        }
    }

    private static Class<?> findMatchingBaseType(Class<?> implClass) {
        final String fullName = implClass.getName();
        final String expectedBaseName = fullName.substring(0, fullName.length() - 4);

        for (Class<?> iface : implClass.getInterfaces()) {
            if (iface.getName().equals(expectedBaseName)) {
                return iface;
            }
        }
        final Class<?> superClass = implClass.getSuperclass();
        if (superClass != null && superClass != Object.class && superClass.getName().equals(expectedBaseName)) {
            return superClass;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<Class<? extends Annotation>> loadOptionalAnnotations(ClassLoader classLoader) {
        final List<Class<? extends Annotation>> result = new ArrayList<>();
        for (String name : COMPONENT_ANNOTATION_NAMES) {
            try {
                final Class<?> cls = Class.forName(name, false, classLoader);
                if (cls.isAnnotation()) {
                    result.add((Class<? extends Annotation>) cls);
                }
            } catch (ClassNotFoundException ignored) {
            }
        }
        return result;
    }

    private static boolean hasAnyAnnotation(Class<?> cls, List<Class<? extends Annotation>> annotations) {
        for (Class<? extends Annotation> ann : annotations) {
            if (cls.isAnnotationPresent(ann)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMapStructMapperBytecodeAnnotation(Class<?> baseType, ClassLoader classLoader) {
        final String resourcePath = baseType.getName().replace('.', '/') + ".class";
        final ClassLoader cl = baseType.getClassLoader() != null ? baseType.getClassLoader() : classLoader;
        if (cl == null) {
            return false;
        }
        try (InputStream is = cl.getResourceAsStream(resourcePath)) {
            if (is == null) {
                return false;
            }
            final byte[] bytecode = is.readAllBytes();
            return containsBytes(bytecode, MAPPER_DESCRIPTOR_BYTES);
        } catch (IOException ignored) {
            return false;
        }
    }

    private static boolean containsBytes(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
