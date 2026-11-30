# trustlist-validator-lib

Validates a certificate or certificate chain against a signed ETSI TS 119 602 PID providers list.
The implementation uses the EUDI ETSI 119 6x2 library, currently version `0.5.0-alpha.1`.

## Usage

Configure the trust list signing public key independently of the downloaded list. Do not obtain it
from the list's own JWS header: a valid signature alone does not establish trust in the signer.
The same configured key is used for every URI passed to a validator instance; use separate instances
for lists with different signers.

```java
PublicKey listSigningKey = /* load the trusted public key from configuration */;
URI listUri = URI.create("https://tillitsliste.test.eidas2sandkasse.net/no_eidas2sandkasse_test_pid");

try (TrustlistValidator validator = new TrustlistValidator(listSigningKey)) {
    boolean trusted = validator.validate(listUri, certificate);
}
```

For a chain, pass `List<X509Certificate>` in leaf-first order with the intermediate certificates
needed to reach the listed CA. A `false` result means the certificate was not trusted. Invalid
arguments throw `IllegalArgumentException`; loading, signature, format and other indeterminate
errors throw `TrustlistException`. Close the validator when it is no longer needed.

`TrustlistValidatorConfig` controls connection and total request timeouts and HTTP caching.
Caching follows response cache headers; cached responses are checked again for signature and
expiration on every validation. List expiration is strict and `clockSkew` must be zero.

## Scope and limitations

- Accepts compact signed JWS containing a 119 602 JSON LoTE, over HTTPS without redirects.
  The caller must choose a trusted list URL and signing key.
- Checks the PID list type and status determination approach, considers PID issuance services
  only, and rejects lists with explicit service statuses or pointers to other lists. Other 602
  profiles and 612 lists are not implemented.
- Checks the list signature, issue time and `NextUpdate`; it does not persist sequence numbers
  or protect against replay of an older, still-valid signed list.
- A listed certificate is directly trusted by exact DER match after its validity period is
  checked. Direct trust does not perform certificate revocation checks or enforce the full ETSI
  PID certificate profile. For a listed CA, PKIX validation uses the JDK's default revocation
  checking. An undetermined revocation status is an error.
- This library is not yet wired into `eudiw-verifier-service`; its existing trust list handling
  remains unchanged.

## Tests

Run `mvn -f libs/trustlist-validator-lib/pom.xml test` with Java 25 and Maven.
