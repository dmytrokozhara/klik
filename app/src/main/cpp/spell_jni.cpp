// Spell checking for the ✦ fix button: Hunspell finds words that aren't in the dictionary and
// this file adds keyboard-aware candidates (a neighbouring key, swapped or doubled letters),
// which Hunspell's own suggestions often miss ("моєна" → "можна").
#include <jni.h>
#include <hunspell.hxx>
#include <algorithm>
#include <cstdint>
#include <map>
#include <memory>
#include <string>
#include <vector>

namespace {

using U32 = std::u32string;

U32 fromUtf8(const std::string &s) {
    U32 out;
    for (size_t i = 0; i < s.size();) {
        unsigned char c = s[i];
        char32_t cp;
        int n;
        if (c < 0x80) { cp = c; n = 1; }
        else if ((c >> 5) == 6) { cp = c & 0x1F; n = 2; }
        else if ((c >> 4) == 14) { cp = c & 0x0F; n = 3; }
        else { cp = c & 0x07; n = 4; }
        for (int k = 1; k < n && i + k < s.size(); ++k) cp = (cp << 6) | (s[i + k] & 0x3F);
        out += cp;
        i += n;
    }
    return out;
}

std::string toUtf8(const U32 &s) {
    std::string out;
    for (char32_t cp : s) {
        if (cp < 0x80) out += char(cp);
        else if (cp < 0x800) { out += char(0xC0 | (cp >> 6)); out += char(0x80 | (cp & 0x3F)); }
        else if (cp < 0x10000) { out += char(0xE0 | (cp >> 12)); out += char(0x80 | ((cp >> 6) & 0x3F)); out += char(0x80 | (cp & 0x3F)); }
        else { out += char(0xF0 | (cp >> 18)); out += char(0x80 | ((cp >> 12) & 0x3F)); out += char(0x80 | ((cp >> 6) & 0x3F)); out += char(0x80 | (cp & 0x3F)); }
    }
    return out;
}

struct Keyboard {
    std::map<char32_t, std::pair<int, int>> pos;
    U32 alphabet;
    explicit Keyboard(const std::vector<U32> &rows) {
        for (int r = 0; r < (int) rows.size(); ++r)
            for (int c = 0; c < (int) rows[r].size(); ++c) {
                pos[rows[r][c]] = {r, c};
                if (rows[r][c] != U'\'') alphabet += rows[r][c];
            }
    }
    bool adjacent(char32_t a, char32_t b) const {
        auto i = pos.find(a), j = pos.find(b);
        if (i == pos.end() || j == pos.end()) return false;
        int dr = std::abs(i->second.first - j->second.first);
        int dc = i->second.second - j->second.second;
        return dr == 0 ? std::abs(dc) == 1 : dr == 1 && std::abs(dc) <= 1;
    }
};

const Keyboard &uaKeyboard() {
    static Keyboard k({U"йцукенгшщзхї", U"фівапролджє'", U"ячсмитьбюґ"});
    return k;
}

const Keyboard &enKeyboard() {
    static Keyboard k({U"qwertyuiop", U"asdfghjkl", U"zxcvbnm"});
    return k;
}

char32_t lower(char32_t c) {
    if (c >= U'A' && c <= U'Z') return c + 32;
    if (c >= 0x410 && c <= 0x42F) return c + 32;
    if (c >= 0x400 && c <= 0x40F) return c + 80;
    if (c == 0x490) return 0x491;
    return c;
}

// All words one edit away, with a cost: a neighbouring key or a doubled letter is cheap.
void edits(const Keyboard &k, const U32 &w, double base, std::map<U32, double> &out, bool full) {
    auto put = [&](const U32 &s, double c) {
        auto it = out.find(s);
        if (it == out.end() || it->second > base + c) out[s] = base + c;
    };
    for (size_t i = 0; i < w.size(); ++i)
        put(w.substr(0, i) + w.substr(i + 1), (i > 0 && w[i] == w[i - 1]) ? 0.4 : 0.9);
    for (size_t i = 0; i + 1 < w.size(); ++i) {
        U32 t = w;
        std::swap(t[i], t[i + 1]);
        put(t, 0.6);
    }
    for (size_t i = 0; i < w.size(); ++i)
        for (char32_t c : k.alphabet) {
            if (c == lower(w[i])) continue;
            bool adj = k.adjacent(lower(w[i]), c);
            if (!full && !adj) continue;
            U32 s = w;
            s[i] = c;
            put(s, adj ? 0.5 : 1.0);
        }
    if (full)
        for (size_t i = 0; i <= w.size(); ++i)
            for (char32_t c : k.alphabet) {
                U32 s = w.substr(0, i) + c + w.substr(i);
                put(s, (i > 0 && lower(w[i - 1]) == c) ? 0.5 : 0.9);
            }
}

struct Checker {
    std::unique_ptr<Hunspell> ua, enGb, enUs;
};

bool spellIn(Hunspell *h, const std::string &w) { return h && h->spell(w); }

std::string jstr(JNIEnv *env, jstring s) {
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

jbyteArray toBytes(JNIEnv *env, const std::string &s) {
    jbyteArray a = env->NewByteArray((jsize) s.size());
    env->SetByteArrayRegion(a, 0, (jsize) s.size(), reinterpret_cast<const jbyte *>(s.data()));
    return a;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_kozhara_klik_SpellNative_init(JNIEnv *env, jobject, jstring ukAff, jstring ukDic,
                                       jstring gbAff, jstring gbDic, jstring usAff, jstring usDic) {
    auto *c = new Checker();
    c->ua = std::make_unique<Hunspell>(jstr(env, ukAff).c_str(), jstr(env, ukDic).c_str());
    c->enGb = std::make_unique<Hunspell>(jstr(env, gbAff).c_str(), jstr(env, gbDic).c_str());
    c->enUs = std::make_unique<Hunspell>(jstr(env, usAff).c_str(), jstr(env, usDic).c_str());
    return reinterpret_cast<jlong>(c);
}

// True if the word is in the dictionary of its script (Cyrillic → Ukrainian, Latin → English).
extern "C" JNIEXPORT jboolean JNICALL
Java_com_kozhara_klik_SpellNative_check(JNIEnv *env, jobject, jlong handle, jstring word, jboolean ua) {
    auto *c = reinterpret_cast<Checker *>(handle);
    std::string w = jstr(env, word);
    if (ua) return spellIn(c->ua.get(), w);
    return spellIn(c->enGb.get(), w) || spellIn(c->enUs.get(), w);
}

// Likely corrections, best first, as "word\tcost" lines.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_kozhara_klik_SpellNative_candidates(JNIEnv *env, jobject, jlong handle, jstring word, jboolean ua) {
    auto *c = reinterpret_cast<Checker *>(handle);
    std::string w8 = jstr(env, word);
    U32 w = fromUtf8(w8);
    const Keyboard &k = ua ? uaKeyboard() : enKeyboard();
    auto ok = [&](const U32 &s) {
        std::string s8 = toUtf8(s);
        return ua ? spellIn(c->ua.get(), s8) : (spellIn(c->enGb.get(), s8) || spellIn(c->enUs.get(), s8));
    };

    std::map<U32, double> one, found;
    edits(k, w, 0, one, true);
    for (auto &[s, cost] : one) if (ok(s)) found[s] = cost;
    if (w.size() <= 12) {
        // Two slips: only cheap ones (neighbouring keys, swaps, doubled letters), or this explodes.
        std::map<U32, double> two;
        for (auto &[s, cost] : one) if (cost <= 0.9) edits(k, s, cost, two, false);
        for (auto &[s, cost] : two) if (cost <= 1.6 && !found.count(s) && ok(s)) found[s] = cost;
    }
    // Hunspell's own suggestions: phonetic and word-split ideas ("моє на").
    Hunspell *h = ua ? c->ua.get() : c->enGb.get();
    int rank = 0;
    for (auto &s8 : h->suggest(w8)) {
        U32 s = fromUtf8(s8);
        double cost = 0.9 + 0.1 * rank++;
        auto it = found.find(s);
        if (it == found.end() || it->second > cost) found[s] = std::min(it == found.end() ? 9.0 : it->second, cost);
    }

    std::vector<std::pair<double, U32>> list;
    for (auto &[s, cost] : found) list.push_back({cost, s});
    std::stable_sort(list.begin(), list.end(), [](auto &a, auto &b) { return a.first < b.first; });
    std::string out;
    for (size_t i = 0; i < list.size() && i < 6; ++i) {
        out += toUtf8(list[i].second);
        out += '\t';
        out += std::to_string(list[i].first);
        out += '\n';
    }
    return toBytes(env, out);
}

extern "C" JNIEXPORT void JNICALL
Java_com_kozhara_klik_SpellNative_free(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Checker *>(handle);
}
