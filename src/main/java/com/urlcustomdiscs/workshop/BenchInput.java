package com.urlcustomdiscs.workshop;

/** One owned input across tab changes; closing consumes its ownership exactly once. */
final class BenchInput<T> {
    private T value;
    private boolean closed;
    T peek(){return value;}
    boolean closed(){return closed;}
    T replace(T next){if(closed)throw new IllegalStateException("The bench session is closed.");T old=value;value=next;return old;}
    T take(){return replace(null);}
    T close(){if(closed)return null;closed=true;T old=value;value=null;return old;}
}
