package kr.seheon.joobjoob.identity;

import java.util.UUID;

/**
 * Published inside the withdrawal transaction, just before the user and every row that cascades from it are deleted.
 * Listeners run synchronously in that transaction, so they keep what may outlive the user (a retired handle, weekly
 * totals) and the whole withdrawal commits or rolls back as one. A withdrawal replayed after a backup restore
 * publishes it again.
 */
public record UserWithdrawing(UUID user) {
}
