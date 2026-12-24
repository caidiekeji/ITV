package org.itv.capability;

import java.util.LinkedHashMap;
import java.util.Map;

/** Outcome of a capability invocation. Registry never throws; failures are values. */
public final class Result {
    public enum Status { OK, UNSUPPORTED, ERROR }

    public final Status status;
    public final String provider;
    public final String message;
    public final Map<String, Object> data;

    private Result(Status status, String provider, String message, Map<String, Object> data) {
        this.status = status;
        this.provider = provider;
        this.message = message == null ? "" : message;
        this.data = data == null ? new LinkedHashMap<String, Object>() : data;
    }

    public static Result ok(String provider, String message, Map<String, Object> data) {
        return new Result(Status.OK, provider, message, data);
    }

    public static Result ok(String provider, Map<String, Object> data) {
        return new Result(Status.OK, provider, "", data);
    }

    public static Result unsupported(String provider, String message) {
        return new Result(Status.UNSUPPORTED, provider, message, null);
    }

    public static Result error(String provider, String message) {
        return new Result(Status.ERROR, provider, message, null);
    }

    public boolean isOk() {
        return status == Status.OK;
    }

    public Result withProvider(String id) {
        return new Result(status, id, message, data);
    }

    @Override
    public String toString() {
        return "Result{" + status + ", " + provider + ", " + message + ", " + data + "}";
    }
}