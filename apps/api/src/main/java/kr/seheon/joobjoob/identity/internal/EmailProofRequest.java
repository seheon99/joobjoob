package kr.seheon.joobjoob.identity.internal;

/** Proof of reading a sign-in mail: either its {@code linkToken}, or the {@code email} it went to and its {@code code}. */
record EmailProofRequest(String linkToken, String email, String code) {
}
