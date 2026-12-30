package org.fossify.messages.daily;

/** One inbox row, held only for the duration of a local query. Never serialized or logged. */
final class SmsRecord {
    final long id;
    final long date;
    final String body;

    SmsRecord(long id, long date, String body) {
        this.id = id;
        this.date = date;
        this.body = body == null ? "" : body;
    }
}
