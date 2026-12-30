package org.fossify.messages.daily;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Independent, local-first sensitive-content signals. These are deliberately broader than the
 * display categories in Report: "登录码", "Your sign-in code" and "自提码" are still secrets.
 */
final class SensitiveContent {
    /** Shared with SmsSanitizer for context-scoped redaction (package-private on purpose). */
    static final Pattern OTP = Pattern.compile(
            "验证码|验证代码|验证数字|校验码|校验数字|动态码|动态密码|动态口令|短信口令|短信密码|"
                    + "一次性密码|一次性口令|登录码|登陆码|登录密码|登陆密码|安全码|安全代码|"
                    + "认证码|认证代码|确认码|确认代码|确认密码|授权码|授权代码|激活码|注册码|"
                    + "绑定码|二次验证|双因素验证|身份验证码|交易验证码|支付密码|服务密码|查询密码|"
                    + "取款密码|口令卡|\\bOTP\\b|\\b2FA\\b|\\bMFA\\b|\\bpasscode\\b|"
                    + "(?:one[ -]?time|verification|security|sign[ -]?in|login|log[ -]?in|"
                    + "authentication|auth|confirmation|access|validation)[ -]?(?:code|password|pin)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PICKUP = Pattern.compile(
            "自提码|自提号|自提编号|自提密码|自提口令|取件码|取货码|提货码|取件号|取货号|提货号|"
                    + "取件编号|取货编号|提货编号|取件密码|取货密码|提货密码|取件口令|取物码|开柜码|"
                    + "签收码|领取码|快递柜|智能柜|自提柜|自提点|驿站|丰巢|菜鸟|兔喜|近邻宝|速递易|"
                    + "妈妈驿站|自提|取件提醒|取件通知|凭码取|凭件取",
            Pattern.CASE_INSENSITIVE);

    private SensitiveContent() {}

    /** Normalizes full-width digits/letters and a few phone punctuation marks; keeps Chinese punctuation. */
    static String normalizeWidth(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= 0xff10 && c <= 0xff19) c = (char) (c - 0xfee0);
            else if (c >= 0xff21 && c <= 0xff3a) c = (char) (c - 0xfee0);
            else if (c >= 0xff41 && c <= 0xff5a) c = (char) (c - 0xfee0);
            else if (c == '\uff0b') c = '+';
            else if (c == '\uff0d') c = '-';
            else if (c == '\uff0e') c = '.';
            else if (c == '\u3000') c = ' ';
            out.append(c);
        }
        return out.toString();
    }

    static boolean looksLikeOtp(String raw) {
        return raw != null && OTP.matcher(normalizeWidth(raw)).find();
    }

    static boolean looksLikePickup(String raw) {
        return raw != null && PICKUP.matcher(normalizeWidth(raw)).find();
    }
}
