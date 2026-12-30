package org.fossify.messages.daily;
import java.util.List;
public class ParcelCases {
    public static void main(String[] args) {
        int failed = 0; for (String code : List.of("12-345678","12-3456A","72-8041","5-12-309","72 8041","89-12345-67","12-34ABCD","72 804123","72 8041A","4 8 1 6 3 2")) {
            String sms = "【菜鸟驿站】包裹已到，取件码 " + code + "，请及时领取。";
            var rows = ParcelParser.parse(List.of(new SmsRecord(1, 100L, sms)));
            String parsed = rows.isEmpty() ? "(empty)" : rows.get(0).code;
            String q = "自提码 " + code + " 怎么用？";
            var prep = PromptBuilder.ask(q,"",q,true,true);
            System.out.printf("%s parsed=%s route=%s sanitized=%s%n",code,parsed,AssistantIntents.route(q),SmsSanitizer.redactFreeText(q,true,true));
            if (!code.equals(parsed) || !prep.user.contains("自提码 [取件码已隐藏] 怎么用？") || !prep.system.contains("自提码 [取件码已隐藏] 怎么用？")) failed++;
            if (!code.equals(parsed) && code.startsWith(parsed)) {
                String tail = code.substring(parsed.length());
                System.out.printf("  suffix=%s after marker: user=%s system=%s%n", tail,prep.user.contains("[取件码已隐藏]"+tail),prep.system.contains("[取件码已隐藏]"+tail));
            }
        }
        if (failed > 0) throw new AssertionError(failed + " cases failed");
    }
}

