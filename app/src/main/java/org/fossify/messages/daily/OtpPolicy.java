package org.fossify.messages.daily;

import java.util.regex.Pattern;

/** Deletion is deliberately stricter than filtering an AI request. */
final class OtpPolicy {
    static final long DELAY = 5 * 60_000L;
    private static final String LABEL = "(?:验证码|校验码|登录码|登陆码|动态码|动态密码|一次性密码|验证代码|短信口令|\\bOTP\\b|\\b(?:verification|login|sign[ -]?in|security|one[ -]?time) code\\b)";
    private static final String CODE = "(?<![A-Za-z0-9-])[0-9]{4,8}(?![A-Za-z0-9-])";
    private static final Pattern MATCH = Pattern.compile(
            LABEL + "\\s*(?:为|是|is)?[\\s:：=【\\[（(]*" + CODE +
            "|" + CODE + "[】\\]）)\\s]*(?:是您?的?|为您?的?|is (?:your )?)\\s*" + LABEL,
            Pattern.CASE_INSENSITIVE);
    private static final Pattern KEEP = Pattern.compile(
            "快递|取件|取货|提货|自提|包裹|寄件|签收|提取码|开门|门禁|入住|核销|兑换|提车|票号|预约|取餐|取票|入场|凭证|提柜|取物|取药|优惠|退订|积分|"
            + "已支付|交易成功|扣款|消费|入账|转账|余额|账单|还款|支出|到账|退款|异常|风险|预警|已登录|"
            + "https?://|www\\.|pickup|pick.up|delivery|parcel|collect|locker|booking|receipt|balance|paid|order|alert",
            Pattern.CASE_INSENSITIVE);

    static boolean eligible(String raw) {
        if (raw == null || raw.length() > 500) return false;
        String body = SensitiveContent.normalizeWidth(raw);
        return !SensitiveContent.looksLikePickup(body) && !KEEP.matcher(body).find()
                && MATCH.matcher(body).find();
    }
}
