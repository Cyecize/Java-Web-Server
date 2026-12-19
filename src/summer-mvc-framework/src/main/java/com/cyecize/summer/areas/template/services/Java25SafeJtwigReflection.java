package com.cyecize.summer.areas.template.services;

import org.jtwig.reflection.model.java.JavaClass;
import org.jtwig.reflection.model.java.JavaClassFactory;
import org.jtwig.reflection.model.java.JavaClassManager;
import org.jtwig.reflection.model.java.JavaConstant;
import org.jtwig.reflection.model.java.JavaField;
import org.jtwig.reflection.model.java.JavaMethod;
import org.jtwig.reflection.model.java.JavaMethods;
import org.jtwig.reflection.model.java.MethodSignature;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Installs a Java 25-safe {@link JavaClassFactory} into JTwig's {@link JavaClassManager}.
 * <p>
 * Stock JTwig 5.87 calls {@code Field.setAccessible(true)} and {@code Method.setAccessible(true)}
 * unconditionally on every declared member of every reflected type — which throws
 * {@code InaccessibleObjectException} on Java 17/21/25 for JDK dynamic proxies
 * ({@code jdk.proxyN.$Proxy*}, whose synthetic modules cannot be opened via {@code --add-opens})
 * as well as un-opened JDK classes ({@code java.time.*}, {@code java.util.Collections$*}, etc.).
 * <p>
 * This factory uses {@code trySetAccessible()} (never throwing on inaccessible internals) and
 * traverses superclasses and implemented public interfaces so proxy methods remain callable.
 */
public final class Java25SafeJtwigReflection {

    private static volatile boolean installed = false;

    private Java25SafeJtwigReflection() {
    }

    public static void install() {
        if (installed) {
            return;
        }
        synchronized (Java25SafeJtwigReflection.class) {
            if (installed) {
                return;
            }
            try {
                final Field instanceField = JavaClassManager.class.getDeclaredField("INSTANCE");
                instanceField.setAccessible(true);
                instanceField.set(null, new JavaClassManager(
                        new SafeJavaClassFactory(),
                        new ConcurrentHashMap<>()
                ));
                installed = true;
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Failed to install Java 25 safe JTwig reflection factory.", ex);
            }
        }
    }

    static final class SafeJavaClassFactory extends JavaClassFactory {

        @Override
        @SuppressWarnings("rawtypes")
        public JavaClass create(Class type) {
            return this.createInternal(type, new HashSet<>());
        }

        private JavaClass createInternal(Class<?> type, Set<Class<?>> visited) {
            if (type == null || !visited.add(type)) {
                return new JavaClass(
                        type != null ? type : Object.class,
                        Collections.emptyMap(),
                        Collections.emptyMap(),
                        Collections.emptyMap()
                );
            }

            final Map<String, JavaConstant> constants = new HashMap<>();
            final Map<String, JavaField> fields = new HashMap<>();
            final Map<String, Map<MethodSignature, JavaMethod>> methods = new HashMap<>();

            this.extractFieldsSafely(type, constants, fields);
            this.extractMethodsSafely(type, methods);

            final Map<String, JavaMethods> javaMethods = new HashMap<>();
            for (Map.Entry<String, Map<MethodSignature, JavaMethod>> entry : methods.entrySet()) {
                javaMethods.put(entry.getKey(), new JavaMethods(entry.getValue()));
            }

            final JavaClass javaClass = new JavaClass(type, constants, fields, javaMethods);

            final Class<?> superclass = type.getSuperclass();
            if (superclass != null && superclass != Object.class) {
                javaClass.merge(this.createInternal(superclass, visited));
            }

            // Merge public interfaces (essential for jdk.proxy* dynamic proxies & unmodifiable JDK wrappers)
            for (Class<?> iface : type.getInterfaces()) {
                javaClass.merge(this.createInternal(iface, visited));
            }

            return javaClass;
        }

        private void extractFieldsSafely(Class<?> type,
                                         Map<String, JavaConstant> constants,
                                         Map<String, JavaField> fields) {
            final Set<Field> allFields = new LinkedHashSet<>();
            Collections.addAll(allFields, type.getFields());
            Collections.addAll(allFields, type.getDeclaredFields());

            for (Field field : allFields) {
                if (field.isSynthetic()) {
                    continue;
                }
                if (!field.trySetAccessible()) {
                    continue;
                }
                if (Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers())) {
                    constants.putIfAbsent(field.getName(), new JavaConstant(field));
                } else {
                    fields.putIfAbsent(field.getName(), new JavaField(field));
                }
            }
        }

        private void extractMethodsSafely(Class<?> type,
                                          Map<String, Map<MethodSignature, JavaMethod>> methods) {
            final Set<Method> allMethods = new LinkedHashSet<>();
            Collections.addAll(allMethods, type.getMethods());
            Collections.addAll(allMethods, type.getDeclaredMethods());

            for (Method method : allMethods) {
                if (method.isSynthetic() && !method.isBridge()) {
                    continue;
                }
                if (!method.trySetAccessible()) {
                    continue;
                }
                final MethodSignature signature = MethodSignature.create(method.getParameterTypes());
                methods.computeIfAbsent(method.getName(), k -> new HashMap<>())
                        .putIfAbsent(signature, new JavaMethod(method));
            }
        }
    }
}
