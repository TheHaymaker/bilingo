#include <jni.h>

#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include "sentencepiece_processor.h"

namespace {

std::mutex g_mu;
std::unordered_map<jlong, sentencepiece::SentencePieceProcessor*> g_procs;
jlong g_next = 1;

sentencepiece::SentencePieceProcessor* find(jlong handle) {
    auto it = g_procs.find(handle);
    return it == g_procs.end() ? nullptr : it->second;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_bilingo_mt_SpmBridge_nativeLoadSpm(JNIEnv* env, jclass /* clazz */, jstring path) {
    if (env == nullptr || path == nullptr) return 0;
    const char* p = env->GetStringUTFChars(path, nullptr);
    if (p == nullptr) return 0;
    auto* proc = new sentencepiece::SentencePieceProcessor();
    const auto status = proc->Load(p);
    env->ReleaseStringUTFChars(path, p);
    if (!status.ok()) {
        delete proc;
        return 0;
    }
    std::lock_guard<std::mutex> lk(g_mu);
    const jlong h = g_next++;
    g_procs[h] = proc;
    return h;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_bilingo_mt_SpmBridge_nativeEncodePieces(
    JNIEnv* env, jclass /* clazz */, jlong handle, jstring text) {
    if (env == nullptr || text == nullptr) return nullptr;
    const char* t = env->GetStringUTFChars(text, nullptr);
    if (t == nullptr) return nullptr;
    std::vector<std::string> pieces;
    {
        std::lock_guard<std::mutex> lk(g_mu);
        auto* proc = find(handle);
        if (proc == nullptr) {
            env->ReleaseStringUTFChars(text, t);
            return nullptr;
        }
        proc->Encode(t, &pieces);
    }
    env->ReleaseStringUTFChars(text, t);

    jclass strCls = env->FindClass("java/lang/String");
    if (strCls == nullptr) return nullptr;
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(pieces.size()), strCls, nullptr);
    for (size_t i = 0; i < pieces.size(); i++) {
        jstring s = env->NewStringUTF(pieces[i].c_str());
        env->SetObjectArrayElement(arr, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return arr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_bilingo_mt_SpmBridge_nativeDecodePieces(
    JNIEnv* env, jclass /* clazz */, jlong handle, jobjectArray pieces) {
    if (env == nullptr || pieces == nullptr) return nullptr;
    const jsize n = env->GetArrayLength(pieces);
    std::vector<std::string> ps;
    ps.reserve(n);
    for (jsize i = 0; i < n; i++) {
        jstring s = static_cast<jstring>(env->GetObjectArrayElement(pieces, i));
        if (s == nullptr) continue;
        const char* c = env->GetStringUTFChars(s, nullptr);
        if (c != nullptr) ps.emplace_back(c);
        env->ReleaseStringUTFChars(s, c);
        env->DeleteLocalRef(s);
    }
    std::string out;
    {
        std::lock_guard<std::mutex> lk(g_mu);
        auto* proc = find(handle);
        if (proc == nullptr) return nullptr;
        proc->Decode(ps, &out);
    }
    return env->NewStringUTF(out.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_bilingo_mt_SpmBridge_nativeFree(JNIEnv* /* env */, jclass /* clazz */, jlong handle) {
    std::lock_guard<std::mutex> lk(g_mu);
    auto it = g_procs.find(handle);
    if (it != g_procs.end()) {
        delete it->second;
        g_procs.erase(it);
    }
}
