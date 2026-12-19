package com.cyecize.summer.areas.integrations.scheduling;

import com.cyecize.ioc.annotations.PreDestroy;
import com.cyecize.ioc.annotations.Service;
import com.cyecize.ioc.handlers.ServicePostProcessor;
import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.summer.common.annotations.Scheduled;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Magic-IoC {@link ServicePostProcessor} imported by {@code @EnableScheduling}.
 * Discovers {@link Scheduled}-annotated zero-argument methods and schedules them cleanly,
 * dispatching task execution on Java 25 Virtual Threads and cancelling all tasks on {@code @PreDestroy}.
 */
@Service
public class ScheduledTaskPostProcessor implements ServicePostProcessor, AutoCloseable {

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        final Thread t = new Thread(r, "summer-scheduler");
        t.setDaemon(true);
        return t;
    });

    private final List<ScheduledFuture<?>> scheduledTasks = new CopyOnWriteArrayList<>();

    @Override
    public Object postProcessAfterInitialization(Object instance, ServiceDetails serviceDetails) {
        if (instance == null || serviceDetails.getServiceType() == null) {
            return instance;
        }

        for (Method method : serviceDetails.getServiceType().getDeclaredMethods()) {
            final Scheduled scheduled = method.getAnnotation(Scheduled.class);
            if (scheduled == null) {
                continue;
            }
            if (method.getParameterCount() != 0) {
                throw new IllegalStateException(
                        "@Scheduled method '" + serviceDetails.getServiceType().getSimpleName() + "." + method.getName()
                                + "' must declare zero parameters."
                );
            }
            method.setAccessible(true);

            final long fixedRate = scheduled.fixedRate();
            final long fixedDelay = scheduled.fixedDelay();
            final long initialDelay = Math.max(0L, scheduled.initialDelay());

            if (fixedRate <= 0 && fixedDelay <= 0) {
                throw new IllegalStateException(
                        "@Scheduled method '" + serviceDetails.getServiceType().getSimpleName() + "." + method.getName()
                                + "' must specify a positive fixedRate or fixedDelay."
                );
            }

            final Runnable task = () -> {
                try {
                    final Object target = serviceDetails.getInstance() != null ? serviceDetails.getInstance() : instance;
                    method.invoke(target);
                } catch (Throwable t) {
                    t.printStackTrace();
                }
            };

            if (fixedRate > 0) {
                final ScheduledFuture<?> future = this.scheduler.scheduleAtFixedRate(
                        () -> Thread.ofVirtual().name("summer-scheduled-").start(task),
                        initialDelay,
                        fixedRate,
                        TimeUnit.MILLISECONDS
                );
                this.scheduledTasks.add(future);
            } else {
                final ScheduledFuture<?> future = this.scheduler.scheduleWithFixedDelay(
                        task,
                        initialDelay,
                        fixedDelay,
                        TimeUnit.MILLISECONDS
                );
                this.scheduledTasks.add(future);
            }
        }

        return instance;
    }

    @PreDestroy
    @Override
    public void close() {
        for (ScheduledFuture<?> future : this.scheduledTasks) {
            future.cancel(false);
        }
        this.scheduledTasks.clear();
        this.scheduler.shutdown();
        try {
            if (!this.scheduler.awaitTermination(3, TimeUnit.SECONDS)) {
                this.scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            this.scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
