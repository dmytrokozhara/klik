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

// Keyboards by their rows ("йцукен…\nфіва…"), built once.
const Keyboard &keyboardFor(const std::string &rows8) {
    static std::map<std::string, std::unique_ptr<Keyboard>> cache;
    auto it = cache.find(rows8);
    if (it != cache.end()) return *it->second;
    std::vector<U32> rows;
    size_t start = 0;
    while (start <= rows8.size()) {
        size_t nl = rows8.find('\n', start);
        if (nl == std::string::npos) nl = rows8.size();
        if (nl > start) rows.push_back(fromUtf8(rows8.substr(start, nl - start)));
        start = nl + 1;
    }
    auto k = std::make_unique<Keyboard>(rows);
    auto &ref = *k;
    cache[rows8] = std::move(k);
    return ref;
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

// One Hunspell dictionary per handle; Kotlin decides which languages to load.
extern "C" JNIEXPORT jlong JNICALL
Java_com_kozhara_klik_SpellNative_open(JNIEnv *env, jobject, jstring aff, jstring dic) {
    return reinterpret_cast<jlong>(new Hunspell(jstr(env, aff).c_str(), jstr(env, dic).c_str()));
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_kozhara_klik_SpellNative_check(JNIEnv *env, jobject, jlong handle, jstring word) {
    return reinterpret_cast<Hunspell *>(handle)->spell(jstr(env, word));
}

// Likely corrections, best first, as "word\tcost" lines. [rows]: the language's keyboard rows.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_kozhara_klik_SpellNative_candidates(JNIEnv *env, jobject, jlong handle, jstring word, jstring rows) {
    auto *h = reinterpret_cast<Hunspell *>(handle);
    std::string w8 = jstr(env, word);
    U32 w = fromUtf8(w8);
    const Keyboard &k = keyboardFor(jstr(env, rows));
    auto ok = [&](const U32 &s) { return h->spell(toUtf8(s)); };

    std::map<U32, double> one, found;
    edits(k, w, 0, one, true);
    for (auto &[s, cost] : one) if (ok(s)) found[s] = cost;
    if (w.size() <= 12) {
        // Two slips: only cheap ones (neighbouring keys, swaps, doubled letters), or this explodes.
        std::map<U32, double> two;
        for (auto &[s, cost] : one) if (cost <= 0.9) edits(k, s, cost, two, false);
        for (auto &[s, cost] : two) if (cost <= 1.6 && !found.count(s) && ok(s)) found[s] = cost;
    }
    // Hunspell's own suggestions: phonetic and word-split ideas.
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
Java_com_kozhara_klik_SpellNative_close(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Hunspell *>(handle);
}
