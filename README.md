# gRPC Micrometer Observation NPE Reproduction

Reproduces a `NullPointerException` in `DefaultGrpcClientObservationConvention#getLowCardinalityKeyValues` when `NameResolver` returns an empty authority string.

## Problem

When a custom gRPC `NameResolver` returns `""` for `getServiceAuthority()`, the `ObservationGrpcClientInterceptor` fails to handle this edge case:

1. `next.authority()` returns `""`
2. `new URI(null, "", null, null, null)` throws `URISyntaxException`
3. Exception is silently caught, `peerName` remains `null`
4. `LowCardinalityKeyNames.PEER_NAME.withValue(context.getPeerName())` passes `null`
5. `ImmutableKeyValue.requireNonNull(value)` throws NPE

## Stack Trace

```
java.lang.NullPointerException
    at java.base/java.util.Objects.requireNonNull(Objects.java:220)
    at io.micrometer.common.ImmutableKeyValue.<init>(ImmutableKeyValue.java:38)
    at io.micrometer.common.KeyValue.of(KeyValue.java:48)
    at io.micrometer.common.docs.KeyName.withValue(KeyName.java:46)
    at io.micrometer.core.instrument.binder.grpc.DefaultGrpcClientObservationConvention.getLowCardinalityKeyValues(DefaultGrpcClientObservationConvention.java:51)
    ...
```

## Reproduce

### One-line command (requires `mvn` with network access to Maven Central):

```bash
mvn compile exec:java -q
```

## Solution

Ensure `NameResolver.getServiceAuthority()` always returns a non-empty, valid authority string. If no authority is configured, derive one from the service path or use a fallback value like `grpc-default-authority`.
