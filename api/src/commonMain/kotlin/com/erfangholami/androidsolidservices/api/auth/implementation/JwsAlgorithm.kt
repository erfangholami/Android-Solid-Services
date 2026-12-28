package com.erfangholami.androidsolidservices.api.auth.implementation

/**
 * The signature algorithms of JSON Web Signature (RFC 7518, section 3.1) that the library can use.
 *
 * They are in the order in which the library selects one for its DPoP proofs. The `PS` algorithms are last,
 * because the Community Solid Server refuses them in a proof.
 */
internal enum class JwsAlgorithm(val kind: Kind, val hashBits: Int) {
    ES256(Kind.EC, 256),
    ES384(Kind.EC, 384),
    ES512(Kind.EC, 512),
    RS256(Kind.RSA_PKCS1, 256),
    RS384(Kind.RSA_PKCS1, 384),
    RS512(Kind.RSA_PKCS1, 512),
    PS256(Kind.RSA_PSS, 256),
    PS384(Kind.RSA_PSS, 384),
    PS512(Kind.RSA_PSS, 512),
    ;

    enum class Kind { EC, RSA_PSS, RSA_PKCS1 }

    /** The curve of the keys for this algorithm, or `null` when it uses RSA keys. */
    val curve: EcCurve? get() = EcCurve.entries.firstOrNull { it.algorithm == this }

    companion object {
        fun of(name: String?): JwsAlgorithm? = entries.firstOrNull { it.name == name }
    }
}

/**
 * The curves of the keys for the `ES` algorithms (RFC 7518, section 6.2.1.1).
 *
 * @property coordinateSize the number of bytes of one coordinate, and of one half of a signature.
 */
internal enum class EcCurve(val jwkName: String, val coordinateSize: Int) {
    P256("P-256", 32),
    P384("P-384", 48),
    P521("P-521", 66),
    ;

    val algorithm: JwsAlgorithm
        get() = when (this) {
            P256 -> JwsAlgorithm.ES256
            P384 -> JwsAlgorithm.ES384
            P521 -> JwsAlgorithm.ES512
        }
}
