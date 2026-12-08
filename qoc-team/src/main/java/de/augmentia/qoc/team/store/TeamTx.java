package de.augmentia.qoc.team.store;

/**
 * Transaction-bound view of {@link TeamStore}.
 *
 * <p>The JDBC adapter implements this interface with a thread-bound
 * connection, so every write inside one {@code inTransaction} block shares the
 * same database transaction.</p>
 */
public interface TeamTx extends TeamStore {
}
