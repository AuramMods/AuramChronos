package art.arcane.auramchronos;

public interface Lifetime {
    java.util.concurrent.atomic.AtomicLong BIRTHS = new java.util.concurrent.atomic.AtomicLong();
    long auramchronos$chronosLifetime();
}
