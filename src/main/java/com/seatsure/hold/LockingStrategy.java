package com.seatsure.hold;

/**
 * Three ways to stop two users from holding the same seat. SeatSure uses ATOMIC_UPDATE;
 * the other two exist so LockingStrategyComparisonIT can measure them side by side.
 */
public enum LockingStrategy {
    /** One conditional UPDATE ... WHERE status = 'AVAILABLE'. The check and the write are a single statement. */
    ATOMIC_UPDATE,
    /** SELECT ... FOR UPDATE locks the rows first; other buyers of those seats wait in line. */
    PESSIMISTIC,
    /** Read without locking, write with WHERE version = ?; whoever writes second gets a version conflict. */
    OPTIMISTIC
}
