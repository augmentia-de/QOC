package de.augmentia.qoc.workflowrunner.factory.gate;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Counts SQL statements per operation for N+1 detection. A datasource proxy
 * delegates to the wrapped datasource and increments the counter on every
 * {@code execute*} call of a prepared/regular statement. Operation boundaries
 * are managed explicitly via {@link #beginOperation}/{@link #endOperation}.
 */
public final class SqlQueryCounter {

    public SqlQueryCounter() {}

    private final Map<String, AtomicInteger> counts = new ConcurrentHashMap<>();
    private final ThreadLocal<String> currentOperation = ThreadLocal.withInitial(() -> "default");

    public void beginOperation(String name) {
        currentOperation.set(name == null || name.isBlank() ? "default" : name);
        counts.putIfAbsent(currentOperation.get(), new AtomicInteger(0));
    }

    public void recordQuery() {
        String op = currentOperation.get();
        counts.computeIfAbsent(op, k -> new AtomicInteger(0)).incrementAndGet();
    }

    public void endOperation() {
        currentOperation.set("default");
    }

    public int count(String operation) {
        AtomicInteger c = counts.get(operation);
        return c == null ? 0 : c.get();
    }

    public Map<String, Integer> snapshot() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, AtomicInteger> e : counts.entrySet()) {
            out.put(e.getKey(), e.getValue().get());
        }
        return out;
    }

    public int maxQueriesPerOperation() {
        int max = 0;
        for (AtomicInteger c : counts.values()) max = Math.max(max, c.get());
        return max;
    }

    public List<String> violations(int max) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : snapshot().entrySet()) {
            if (e.getValue() > max) {
                out.add(e.getKey() + ": " + e.getValue() + " queries > " + max);
            }
        }
        return out;
    }

    /** Wraps a datasource so every statement execution is counted. */
    public DataSource countingDataSource(DataSource delegate) {
        if (delegate == null) return null;
        return (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(), new Class<?>[]{DataSource.class},
                new DataSourceHandler(delegate, this));
    }

    private static final class DataSourceHandler implements InvocationHandler {
        private final DataSource delegate;
        private final SqlQueryCounter counter;

        DataSourceHandler(DataSource delegate, SqlQueryCounter counter) {
            this.delegate = delegate;
            this.counter = counter;
        }

        @Override
        public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
            Object result = method.invoke(delegate, args);
            if (result instanceof Connection conn) {
                return countingConnection(conn, counter);
            }
            return result;
        }
    }

    /** Wraps a connection so statement executions are counted. */
    public static Connection countingConnection(Connection delegate, SqlQueryCounter counter) {
        if (delegate == null) return null;
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                new ConnectionHandler(delegate, counter));
    }

    private static final class ConnectionHandler implements InvocationHandler {
        private final Connection delegate;
        private final SqlQueryCounter counter;

        ConnectionHandler(Connection delegate, SqlQueryCounter counter) {
            this.delegate = delegate;
            this.counter = counter;
        }

        @Override
        public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
            Object result = method.invoke(delegate, args);
            if (result instanceof PreparedStatement ps) {
                return countingPreparedStatement(ps, counter);
            }
            if (result instanceof Statement st) {
                return countingStatement(st, counter);
            }
            return result;
        }
    }

    private static PreparedStatement countingPreparedStatement(PreparedStatement delegate, SqlQueryCounter counter) {
        return (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(), new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> {
                    if (method.getName().startsWith("execute")) counter.recordQuery();
                    return method.invoke(delegate, args);
                });
    }

    private static Statement countingStatement(Statement delegate, SqlQueryCounter counter) {
        return (Statement) Proxy.newProxyInstance(
                Statement.class.getClassLoader(), new Class<?>[]{Statement.class},
                (proxy, method, args) -> {
                    if (method.getName().startsWith("execute")) counter.recordQuery();
                    return method.invoke(delegate, args);
                });
    }
}