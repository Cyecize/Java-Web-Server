package com.cyecize.summer.areas.integrations.async;

import com.cyecize.ioc.annotations.PreDestroy;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.ioc.handlers.MethodInvocationChain;
import com.cyecize.ioc.handlers.ServiceMethodAspectHandler;
import com.cyecize.summer.areas.security.UserDetailsContextHolder;
import com.cyecize.summer.areas.security.interfaces.UserDetails;
import com.cyecize.summer.common.annotations.Async;

import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Magic-IoC method aspect handler for {@link Async}, dispatching method execution to
 * Java 25 Virtual Threads with read-only security identity propagation and graceful shutdown.
 */
@Service
public class AsyncAspectHandler implements ServiceMethodAspectHandler<Async>, AutoCloseable {

    private final ExecutorService executor = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("summer-async-", 0).factory()
    );

    @Override
    public Object proceed(Async annotation, Method method, Object[] params, MethodInvocationChain invocationChain) {
        final Class<?> returnType = method.getReturnType();
        final UserDetails callerUser = UserDetailsContextHolder.getUserDetails();

        if (returnType == void.class || returnType == Void.class) {
            this.executor.execute(() -> {
                UserDetailsContextHolder.setUserDetails(callerUser);
                try {
                    invocationChain.proceed();
                } catch (Throwable t) {
                    t.printStackTrace();
                } finally {
                    UserDetailsContextHolder.clear();
                }
            });
            return null;
        }

        if (CompletableFuture.class.isAssignableFrom(returnType) || Future.class.isAssignableFrom(returnType)) {
            final CompletableFuture<Object> resultFuture = new CompletableFuture<>();
            this.executor.execute(() -> {
                UserDetailsContextHolder.setUserDetails(callerUser);
                try {
                    final Object res = invocationChain.proceed();
                    if (res instanceof CompletableFuture<?> nested) {
                        nested.whenComplete((val, err) -> {
                            if (err != null) {
                                resultFuture.completeExceptionally(err);
                            } else {
                                resultFuture.complete(val);
                            }
                        });
                    } else {
                        resultFuture.complete(res);
                    }
                } catch (Throwable t) {
                    resultFuture.completeExceptionally(t);
                } finally {
                    UserDetailsContextHolder.clear();
                }
            });
            return resultFuture;
        }

        throw new IllegalStateException(
                "@Async method '" + method.getDeclaringClass().getSimpleName() + "." + method.getName()
                        + "' must return void, CompletableFuture, or Future, but returns " + returnType.getName()
        );
    }

    @PreDestroy
    @Override
    public void close() {
        this.executor.shutdown();
        try {
            if (!this.executor.awaitTermination(5, TimeUnit.SECONDS)) {
                this.executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            this.executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
