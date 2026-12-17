package cn.local.imswatch;

/** Standalone JVM tests. All input is synthetic, with no device identifiers. */
public final class ReadingTest {
    private static final String SIM1 = "   mPhoneId=0";
    private static final String SIM2 = "   mPhoneId = 1";
    private static final String REG = "  mImsMmTelRegistrationState = ";
    private static final String CAPS = " mMmTelCapabilities=MmTel Capabilities - [";
    private static final String OK = CAPS + "Voice: true Video: false UT: true SMS: true]";
    private static final String LOST = CAPS + "Voice: false Video: false UT: true SMS: false]";
    private static int checks;

    private static void check(boolean pass, String name) {
        if (!pass) throw new AssertionError(name);
        checks++;
    }

    private static Reading parse(String... lines) {
        Reading.Parser parser = new Reading.Parser();
        for (String line : lines) if (parser.accept(line)) break;
        return parser.result();
    }

    private static void expect(Reading r, String state, int voice, int sms, boolean bad) {
        check(state.equals(r.state) && r.voice == voice && r.sms == sms && r.bad() == bad,
                "Expected " + state + " (" + voice + ", " + sms + "), got " + r.code());
    }

    private static void parserChecks() {
        Reading ok = parse("mImsRegistered=false", SIM1, "++++++++++++++++++++++++++++++",
                SIM1, OK, "mImsMmTelEmergencyRegistrationState = 0", REG + "2",
                SIM2, LOST, REG + "0");
        expect(ok, "online", 1, 1, false);
        expect(parse(SIM1, REG + "0", LOST, SIM2, REG + "2", OK), "offline", -1, -1, true);
        expect(parse(SIM2, REG + "0", SIM1, REG + "1", LOST), "registering", -1, -1, false);
        expect(parse(SIM1, REG + "2", CAPS + "Voice: false SMS: true]"), "online", 0, 1, true);
        expect(parse(SIM1, REG + "2", CAPS + "Voice: true SMS: false]"), "online", 1, 0, true);
        expect(parse(SIM1, LOST, REG + "2"), "online", 0, 0, true);

        expect(parse(SIM1, REG + "2", SIM2, LOST), "online", -1, -1, false);
        expect(parse(SIM1, CAPS + "Voice: true]", LOST, REG + "2"), "online", 1, -1, false);
        expect(parse(SIM1, OK, SIM2, REG + "2"), "unknown", -1, -1, false);
        expect(parse(SIM2, REG + "0", LOST), "unknown", -1, -1, false);
        expect(parse(), "unknown", -1, -1, false);
        for (String invalid : new String[]{"", "9", "-1", "2 old log", "null"}) {
            expect(parse(SIM1, REG + invalid, LOST), "unknown", -1, -1, false);
        }
        Reading history = parse(SIM1, "mImsRegistrationOnOff=true", "mImsRegistered=true",
                "old: " + REG + "0", "log: " + LOST, "mImsMmTelEmergencyRegistrationState = 2",
                "mCallIncomingNumber=PRIVATE_MARKER");
        expect(history, "unknown", -1, -1, false);
        check(!history.summary().contains("PRIVATE_MARKER") && !history.code().contains("PRIVATE_MARKER"),
                "Raw diagnostics must not reach the history");
        expect(parse("  Permission Denial: can't dump activity"), "permission", -1, -1, false);
        expect(parse(SIM1, REG + "0", "java.lang.SecurityException: denied"), "permission", -1, -1, false);
    }

    private static void detectorChecks() {
        Reading down = parse(SIM1, REG + "0");
        Reading partial = parse(SIM1, REG + "2", LOST);
        Reading up = parse(SIM1, REG + "2", OK);
        Reading.Detector d = new Reading.Detector();
        check(!d.repeated(down, 0), "First sample");
        check(!d.repeated(down, 9_999), "Too early");
        check(d.repeated(down, 10_000), "Confirmed registration loss");
        check(!d.repeated(up, 12_000), "Recovered");
        check(!d.repeated(down, 23_000), "Recovery cleared the previous event");
        check(!d.repeated(partial, 33_000), "A new failure type needs confirmation");
        check(d.repeated(partial, 43_000), "Confirmed capability loss");
        check(!d.repeated(partial, 150_000), "Stale observations cannot confirm a failure");
        for (String state : new String[]{"permission", "unknown", "registering", "airplane", "nosim"}) {
            d = new Reading.Detector();
            d.repeated(down, 0);
            check(!d.repeated(new Reading(state), 11_000) && !d.repeated(down, 22_000),
                    "Reset pending alert on " + state);
        }
    }

    public static void main(String[] args) {
        parserChecks();
        detectorChecks();
        System.out.println("ReadingTest passed: " + checks + " checks");
    }
}
