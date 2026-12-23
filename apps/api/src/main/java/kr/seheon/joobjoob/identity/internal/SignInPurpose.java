package kr.seheon.joobjoob.identity.internal;

import java.util.Locale;

/** What a sign-in mail may be used for, decided by who asked for it. */
enum SignInPurpose {

	/** Signs in whoever presents it: asked for by a Guest User. */
	SIGN_IN,

	/** Adds the address to the requester's account and nothing else: asked for by an Account User. */
	LINK;

	String stored() {
		return name().toLowerCase(Locale.ROOT);
	}

}
