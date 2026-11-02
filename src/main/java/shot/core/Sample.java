package shot.core;

import java.nio.charset.StandardCharsets;

/** Built-in sample message pair for the settings preview and the self-check. */
public final class Sample {
    private Sample() {}

    public static byte[] request() {
        return ("POST /api/v1/login?next=%2Fhome HTTP/1.1\r\nHost: shop.example.com\r\n"
                + "Cookie: session=deadbeefcafebabe0123456789; theme=dark\r\nAuthorization: Bearer eyJhbGciOi.secret.sig\r\n"
                + "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36\r\nAccept: */*\r\n"
                + "Accept-Encoding: gzip, deflate\r\nAccept-Language: en-US,en;q=0.9\r\nConnection: keep-alive\r\n"
                + "Sec-Fetch-Mode: cors\r\nSec-Fetch-Site: same-origin\r\nSec-Ch-Ua: \"Chromium\";v=\"126\"\r\nSec-Ch-Ua-Mobile: ?0\r\n"
                + "Content-Type: application/json\r\nContent-Length: 49\r\n\r\n"
                + "{\"username\":\"admin\",\"password\":\"Winter2026!\",\"otp\":null}").getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] response() {
        String longVal = "A".repeat(10) + "-a-very-long-unbroken-token-value-".repeat(4);
        return ("HTTP/1.1 200 OK\r\nServer: Apache/2.4.49 (Unix)\r\nContent-Type: application/json\r\n"
                + "Set-Cookie: session=0123456789abcdef; Path=/; HttpOnly\r\nX-Debug-Token: " + longVal + "\r\n"
                + "Content-Length: 120\r\n\r\n"
                + "{\n  \"status\": \"ok\",\n  \"role\": \"administrator\",\n  \"debug\": \"SQLSTATE[42000]: Syntax error near 'admin'\",\n"
                + "  \"next\": \"/home\"\n}").getBytes(StandardCharsets.UTF_8);
    }
}
