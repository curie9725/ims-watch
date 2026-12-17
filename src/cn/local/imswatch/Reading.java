package cn.local.imswatch;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only the three IMS fields survive a sample. -1 means unavailable, never "false". */
final class Reading {
    final String state;
    final int voice, sms;
    Reading(String state) { this(state, -1, -1); }
    Reading(String state, int voice, int sms) {
        this.state = state;
        this.voice = voice;
        this.sms = sms;
    }

    boolean online() { return "online".equals(state); }
    boolean bad() { return "offline".equals(state) || (online() && (voice == 0 || sms == 0)); }
    String code() { return online() ? state + voice + sms : state; }
    String summary() {
        switch (state) {
            case "offline": return "IMS 未注册";
            case "online":
                if (voice == 0 && sms == 0) return "IMS 已注册，语音和短信能力不可用";
                if (voice == 0) return "IMS 已注册，语音能力不可用";
                if (sms == 0) return "IMS 已注册，短信能力不可用";
                if (voice == 1 && sms == 1) return "IMS 已注册，语音和短信能力可用";
                return "IMS 已注册，能力信息不完整";
            case "registering": return "IMS 注册中";
            case "nosim": return "卡 1 未插入";
            case "airplane": return "飞行模式，暂停判断";
            case "permission": return "缺少诊断权限";
            case "checking": return "正在检查 IMS";
            default: return "暂时无法读取 IMS 状态";
        }
    }

    /** The phone dump also contains old logs and a second, usually empty, SIM. */
    static final class Parser {
        private static final Pattern SLOT = Pattern.compile("mPhoneId\\s*=\\s*(\\d+)");
        private static final Pattern REG = Pattern.compile("mImsMmTelRegistrationState\\s*=\\s*(\\d+)");
        private static final Pattern VOICE = Pattern.compile("\\bVoice:\\s*(true|false)\\b");
        private static final Pattern SMS = Pattern.compile("\\bSMS:\\s*(true|false)\\b");
        private int voice = -1, sms = -1, reg = -1;
        private boolean slot0, done, seenCaps, denied;

        private int capability(Pattern pattern, String line) {
            Matcher m = pattern.matcher(line);
            return !m.find() ? -1 : "true".equals(m.group(1)) ? 1 : 0;
        }
        // Returns true when remaining bytes may be discarded without decoding them.
        boolean accept(String raw) {
            if (done) return true;
            String line = raw.trim();
            if (line.startsWith("Permission Denial") || line.startsWith("java.lang.SecurityException")) {
                denied = true;
                return done = true;
            }
            if (!line.startsWith("m")) return false;
            Matcher m = SLOT.matcher(line);
            if (m.matches()) {
                if ("0".equals(m.group(1))) slot0 = true;
                else if (slot0) done = true;
            } else if (slot0) {
                if (line.startsWith("mMmTelCapabilities=") && !seenCaps) {
                    voice = capability(VOICE, line);
                    sms = capability(SMS, line);
                    seenCaps = true;
                } else if (reg == -1 && (m = REG.matcher(line)).matches()) {
                    String value = m.group(1);
                    reg = "2".equals(value) ? 2 : "0".equals(value) ? 0 : "1".equals(value) ? 1 : 3;
                }
                if (reg != -1 && seenCaps) done = true;
            }
            return done;
        }
        Reading result() {
            if (denied) return new Reading("permission");
            if (reg == 2) return new Reading("online", voice, sms);
            if (reg == 0) return new Reading("offline");
            if (reg == 1) return new Reading("registering");
            return new Reading("unknown");
        }
    }

    /** Confirm twice at least 10s apart. Never infer a failure from missing samples. */
    static final class Detector {
        String pending = null;
        long since;
        boolean repeated(Reading r, long elapsed) {
            if (!r.bad()) {
                pending = null;
                return false;
            }
            String kind = r.online() ? "capability" : "registration";
            if (!kind.equals(pending) || elapsed - since > 100_000) {
                pending = kind;
                since = elapsed;
                return false;
            }
            return elapsed - since >= 10_000;
        }
    }
}
