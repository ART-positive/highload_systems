package ru.itmo.courses.common.security;

import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.TransactionManager;
import org.springframework.transaction.interceptor.*;

import java.util.Properties;

public final class UseCaseTransactions {
    private UseCaseTransactions() {}

    @SuppressWarnings("unchecked")
    public static <T> T wrap(T target, TransactionManager manager, String... writes) {
        var source = new NameMatchTransactionAttributeSource();
        var properties = new Properties();
        properties.setProperty("*", "PROPAGATION_REQUIRED,readOnly");
        for (String name : writes) properties.setProperty(name, "PROPAGATION_REQUIRED");
        source.setProperties(properties);
        var advice = new TransactionInterceptor();
        advice.setTransactionManager(manager);
        advice.setTransactionAttributeSource(source);
        var proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(advice);
        return (T) proxy.getProxy();
    }
}
