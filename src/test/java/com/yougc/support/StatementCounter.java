package com.yougc.support;

import org.springframework.beans.factory.config.BeanPostProcessor;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Compte les requêtes SQL préparées (JPA, JdbcTemplate et JdbcClient passent toutes par la même DataSource) : un test
 * de non-régression N+1 compare le nombre de requêtes d'un même endpoint avec peu et beaucoup de données.
 */
public final class StatementCounter {

    private static final AtomicLong COUNT = new AtomicLong();

    private StatementCounter() {
    }

    public static long count() {
        return COUNT.get();
    }

    /** Remplace la DataSource par une enveloppe qui compte les {@code prepareStatement}. */
    public static BeanPostProcessor countingPostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource ds && !Proxy.isProxyClass(bean.getClass())) {
                    return Proxy.newProxyInstance(StatementCounter.class.getClassLoader(), new Class<?>[]{DataSource.class},
                            (proxy, method, args) -> {
                                Object result = invoke(ds, method, args);
                                return result instanceof Connection c && method.getName().equals("getConnection") ? wrap(c) : result;
                            });
                }
                return bean;
            }
        };
    }

    private static Connection wrap(Connection connection) {
        return (Connection) Proxy.newProxyInstance(StatementCounter.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("prepareStatement") || method.getName().equals("prepareCall")) {
                        COUNT.incrementAndGet();
                    }
                    return invoke(connection, method, args);
                });
    }

    private static Object invoke(Object target, java.lang.reflect.Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
