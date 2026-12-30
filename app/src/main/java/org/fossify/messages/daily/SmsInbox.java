package org.fossify.messages.daily;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.Telephony;

import java.util.ArrayList;
import java.util.List;

/** The only place that reads SMS for the assistant. Returns rows in memory, never writes them to logs. */
final class SmsInbox {
    enum Status { OK, NO_PERMISSION, FAILED }

    static final class Loaded {
        final Status status;
        final List<SmsRecord> records;

        Loaded(Status status, List<SmsRecord> records) {
            this.status = status;
            this.records = records;
        }
    }

    static final class Original {
        final Status status;
        final String sender;
        final String body;
        final long date;
        final boolean locked;

        Original(Status status, String sender, String body, long date, boolean locked) {
            this.status = status;
            this.sender = sender;
            this.body = body;
            this.date = date;
            this.locked = locked;
        }
    }

    private SmsInbox() {}

    static boolean canRead(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    static Loaded load(Context context, long fromInclusive, long toInclusive) {
        if (!canRead(context)) return new Loaded(Status.NO_PERMISSION, new ArrayList<>());
        ArrayList<SmsRecord> result = new ArrayList<>();
        ContentResolver resolver = context.getContentResolver();
        try (Cursor cursor = resolver.query(Telephony.Sms.Inbox.CONTENT_URI,
                new String[]{Telephony.Sms._ID, Telephony.Sms.DATE, Telephony.Sms.BODY},
                "date >= ? AND date <= ?",
                new String[]{Long.toString(fromInclusive), Long.toString(toInclusive)},
                "date DESC, _id DESC")) {
            if (cursor == null) return new Loaded(Status.FAILED, new ArrayList<>());
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                long date = cursor.getLong(1);
                String body = cursor.isNull(2) ? "" : cursor.getString(2);
                result.add(new SmsRecord(id, date, body));
            }
            return new Loaded(Status.OK, result);
        } catch (SecurityException denied) {
            return new Loaded(Status.NO_PERMISSION, new ArrayList<>());
        } catch (RuntimeException failed) {
            return new Loaded(Status.FAILED, new ArrayList<>());
        }
    }

    /** Opens exactly one inbox row by the SMS ID captured in a local result. */
    static Original original(Context context, long smsId) {
        if (!canRead(context)) return new Original(Status.NO_PERMISSION, null, null, 0, false);
        if (smsId <= 0) return new Original(Status.FAILED, null, null, 0, false);
        try (Cursor cursor = context.getContentResolver().query(Telephony.Sms.Inbox.CONTENT_URI,
                new String[]{Telephony.Sms._ID, Telephony.Sms.DATE, Telephony.Sms.ADDRESS,
                        Telephony.Sms.BODY, Telephony.Sms.LOCKED},
                "_id = ?", new String[]{Long.toString(smsId)}, null)) {
            if (cursor == null) return new Original(Status.FAILED, null, null, 0, false);
            if (!cursor.moveToFirst()) return new Original(Status.FAILED, null, null, 0, false);
            return new Original(Status.OK, cursor.getString(2),
                    cursor.isNull(3) ? "" : cursor.getString(3), cursor.getLong(1), cursor.getInt(4) != 0);
        } catch (SecurityException denied) {
            return new Original(Status.NO_PERMISSION, null, null, 0, false);
        } catch (RuntimeException failed) {
            return new Original(Status.FAILED, null, null, 0, false);
        }
    }
}
