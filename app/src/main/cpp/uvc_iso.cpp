#include <jni.h>
#include <android/log.h>
#include <linux/usbdevice_fs.h>
#include <sys/ioctl.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <string.h>
#include <stdio.h>
#include <stdlib.h>
#include <atomic>
#include <thread>
#include <vector>

#define TAG "UvcIso"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {

const int MAX_URBS = 24;
const int MAX_PACKETS_PER_URB = 32;
const int KIND_YUYV = 2;

struct Ctx {
    int fd = -1;
    int ep = 0;
    int packetSize = 0;
    int packets = 0;
    int kind = 0;
    int width = 0;
    int height = 0;
    int urbCount = 0;
    usbdevfs_urb* urbs[MAX_URBS] = {nullptr};
    uint8_t* buffers[MAX_URBS] = {nullptr};

    std::thread thread;
    std::atomic<bool> stop{false};

    JavaVM* vm = nullptr;
    jobject sink = nullptr;
    jmethodID onFrame = nullptr;

    std::atomic<long> payloads{0};
    std::atomic<long> bytes{0};
    std::atomic<long> frames{0};
    std::atomic<long> urbErrors{0};
    /** 因 ERR 位或数据不完整而丢弃的帧数 */
    std::atomic<long> badFrames{0};
    /** 只有头、没有数据的空载荷数 */
    std::atomic<long> emptyPayloads{0};

    char lastError[192] = {0};

    std::vector<uint8_t> acc;
    int lastFid = -1;
    /** 本帧已判定不可用，跳过到下一帧起始 */
    bool skipFrame = false;
    // -1 表示尚未学习；从首包判断本设备的 payload 头长度（无头时首字节本身就是 0xFF）
    int headerLen = -1;
    uint8_t firstHex[16] = {0};
    int firstHexLen = 0;
};

void setError(Ctx* ctx, const char* what, int err) {
    snprintf(ctx->lastError, sizeof(ctx->lastError), "%s errno=%d(%s)", what, err, strerror(err));
    LOGW("%s", ctx->lastError);
}

void deliver(Ctx* ctx, JNIEnv* env) {
    if (ctx->acc.empty()) {
        return;
    }
    jbyteArray arr = env->NewByteArray((jsize) ctx->acc.size());
    if (arr == nullptr) {
        ctx->acc.clear();
        return;
    }
    env->SetByteArrayRegion(arr, 0, (jsize) ctx->acc.size(),
                            reinterpret_cast<const jbyte*>(ctx->acc.data()));
    env->CallVoidMethod(ctx->sink, ctx->onFrame, arr, (jint) ctx->acc.size());
    env->DeleteLocalRef(arr);
    ctx->frames.fetch_add(1, std::memory_order_relaxed);
    ctx->acc.clear();
}

void feed(Ctx* ctx, JNIEnv* env, const uint8_t* data, int len) {
    if (len < 2) {
        return;
    }
    // 头长度按 UVC 规范逐包解析；异常值回退到最近一次有效值
    int headerLen = data[0];
    // bHeaderLength 合法范围 2..16；越界才回退到上次有效值
    if (headerLen < 2 || headerLen > 16) {
        headerLen = (ctx->headerLen >= 2 && ctx->headerLen <= 16) ? ctx->headerLen : 0;
    } else {
        ctx->headerLen = headerLen;
    }
    if (ctx->firstHexLen == 0) {
        ctx->firstHexLen = len < 16 ? len : 16;
        memcpy(ctx->firstHex, data, (size_t) ctx->firstHexLen);
    }
    // 空载荷（整包只有头，UVC 里用于标记帧结束）：绝不能把这几个头字节当成图像数据
    if (headerLen >= len) {
        ctx->payloads.fetch_add(1, std::memory_order_relaxed);
        ctx->bytes.fetch_add(len, std::memory_order_relaxed);
        if (ctx->kind != KIND_YUYV && (data[1] & 0x02) != 0 && !ctx->acc.empty()) {
            bool done = ctx->acc.size() >= 4
                    && ctx->acc[0] == 0xFF && ctx->acc[1] == 0xD8
                    && ctx->acc[ctx->acc.size() - 2] == 0xFF
                    && ctx->acc[ctx->acc.size() - 1] == 0xD9;
            if (done) {
                deliver(ctx, env);
            } else {
                ctx->acc.clear();
                ctx->skipFrame = true;
                ctx->badFrames.fetch_add(1, std::memory_order_relaxed);
            }
        }
        ctx->emptyPayloads.fetch_add(1, std::memory_order_relaxed);
        return;
    }
    const uint8_t* payload = data + headerLen;
    int payloadLen = len - headerLen;
    if (payloadLen <= 0) {
        return;
    }
    ctx->payloads.fetch_add(1, std::memory_order_relaxed);
    ctx->bytes.fetch_add(len, std::memory_order_relaxed);

    // bmHeaderInfo: bit0 FID / bit1 EOF / bit5 STI / bit6 ERR
    int info = data[1];
    bool eof = (info & 0x02) != 0;
    bool sti = (info & 0x20) != 0;
    bool err = (info & 0x40) != 0;
    int fid = info & 0x01;

    if (ctx->kind == KIND_YUYV) {
        if (err) {
            ctx->acc.clear();
            ctx->badFrames.fetch_add(1, std::memory_order_relaxed);
            return;
        }
        ctx->acc.insert(ctx->acc.end(), payload, payload + payloadLen);
        int need = ctx->width * ctx->height * 2;
        if ((int) ctx->acc.size() >= need) {
            ctx->acc.resize(need);
            deliver(ctx, env);
            ctx->acc.clear();
        }
        return;
    }

    if (fid != ctx->lastFid) {
        // 新帧开始：无论上一帧状态如何，都从这里重新开始拼
        ctx->acc.clear();
        ctx->skipFrame = false;
        ctx->lastFid = fid;
    }
    if (ctx->skipFrame) {
        // 本帧已被判定不可用：跳过到下一帧起始，避免拼出"半帧+半帧"的假图。
        // 以 SOI 作为帧起始的兜底判断，防止个别设备 FID 不翻转导致永久跳过。
        if (payloadLen >= 2 && payload[0] == 0xFF && payload[1] == 0xD8) {
            ctx->skipFrame = false;
        } else {
            if (eof) {
                ctx->badFrames.fetch_add(1, std::memory_order_relaxed);
            }
            return;
        }
    }
    if (err) {
        // 采集卡标记该段数据不可信：整帧丢弃
        ctx->acc.clear();
        ctx->skipFrame = true;
        ctx->badFrames.fetch_add(1, std::memory_order_relaxed);
        return;
    }
    if (sti) {
        // 静态图标志，不是实时帧
        return;
    }

    ctx->acc.insert(ctx->acc.end(), payload, payload + payloadLen);

    // 关键：若这一段自身以 SOI(FFD8) 开头，说明上一帧中途丢包、这里已是新帧起点，
    // 必须丢弃前面残留的数据，否则会拼出"头尾合法、内容错乱"的假图（表现为变色/错位）。
    if (!ctx->skipFrame && ctx->acc.size() > (size_t) payloadLen
            && payloadLen >= 2 && payload[0] == 0xFF && payload[1] == 0xD8) {
        ctx->acc.erase(ctx->acc.begin(), ctx->acc.end() - payloadLen);
        ctx->badFrames.fetch_add(1, std::memory_order_relaxed);
    }

    // 帧必须以 SOI(FFD8) 开头；否则整帧作废
    if (ctx->acc.size() >= 2
            && !(ctx->acc[0] == 0xFF && ctx->acc[1] == 0xD8)) {
        ctx->acc.clear();
        ctx->skipFrame = true;
        ctx->badFrames.fetch_add(1, std::memory_order_relaxed);
        return;
    }

    bool complete = ctx->acc.size() >= 4
            && ctx->acc[0] == 0xFF && ctx->acc[1] == 0xD8
            && ctx->acc[ctx->acc.size() - 2] == 0xFF
            && ctx->acc[ctx->acc.size() - 1] == 0xD9;
    if (complete) {
        deliver(ctx, env);
    } else if (eof) {
        // 帧已结束但 JPEG 不完整：丢弃，并跳到下一帧
        ctx->acc.clear();
        ctx->skipFrame = true;
        ctx->badFrames.fetch_add(1, std::memory_order_relaxed);
    } else if (ctx->acc.size() > (size_t) (32 * 1024 * 1024)) {
        ctx->acc.clear();
        ctx->skipFrame = true;
    }
}

int submitUrb(Ctx* ctx, int index) {
    usbdevfs_urb* urb = ctx->urbs[index];
    urb->status = 0;
    urb->error_count = 0;
    urb->signr = 0;
    urb->usercontext = reinterpret_cast<void*>(static_cast<intptr_t>(index));
    for (int p = 0; p < ctx->packets; p++) {
        urb->iso_frame_desc[p].status = 0;
        urb->iso_frame_desc[p].actual_length = 0;
        urb->iso_frame_desc[p].length = ctx->packetSize;
    }
    int r = ioctl(ctx->fd, USBDEVFS_SUBMITURB, urb);
    if (r < 0) {
        setError(ctx, "SUBMITURB 失败", errno);
        return -1;
    }
    return 0;
}

void clearUrbs(Ctx* ctx) {
    ctx->stop.store(true);
    for (int i = 0; i < ctx->urbCount; i++) {
        if (ctx->urbs[i] != nullptr) {
            ioctl(ctx->fd, USBDEVFS_DISCARDURB, ctx->urbs[i]);
        }
    }
}

void runLoop(Ctx* ctx) {
    JNIEnv* env = nullptr;
    if (ctx->vm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
        setError(ctx, "AttachCurrentThread 失败", 0);
        return;
    }

    while (!ctx->stop.load(std::memory_order_relaxed)) {
        usbdevfs_urb* done = nullptr;
        // 非阻塞收割：保证 stop() 能立刻返回，避免取流线程 join 卡死导致 ANR
        int r = ioctl(ctx->fd, USBDEVFS_REAPURBNDELAY, &done);
        if (r < 0) {
            int err = errno;
            if (err == EINTR) {
                continue;
            }
            if (err == EAGAIN) {
                usleep(1000);
                continue;
            }
            if (!ctx->stop.load()) {
                setError(ctx, "REAPURB 失败", err);
            }
            ctx->urbErrors.fetch_add(1, std::memory_order_relaxed);
            break;
        }
        if (done == nullptr) {
            continue;
        }
        int index = (int) reinterpret_cast<intptr_t>(done->usercontext);
        if (index < 0 || index >= ctx->urbCount) {
            continue;
        }

        if (done->status == 0) {
            bool broken = false;
            for (int p = 0; p < ctx->packets; p++) {
                if (done->iso_frame_desc[p].status != 0) {
                    broken = true;
                }
            }
            if (broken) {
                // 有包出错：整帧丢弃，避免残缺数据拼出花屏/错位
                ctx->urbErrors.fetch_add(1, std::memory_order_relaxed);
                ctx->acc.clear();
            } else {
                for (int p = 0; p < ctx->packets; p++) {
                    int actual = (int) done->iso_frame_desc[p].actual_length;
                    if (actual > 0) {
                        feed(ctx, env, ctx->buffers[index] + (size_t) p * ctx->packetSize, actual);
                    }
                }
            }
        } else if (!ctx->stop.load()) {
            ctx->urbErrors.fetch_add(1, std::memory_order_relaxed);
            ctx->acc.clear();
        }

        if (ctx->stop.load()) {
            break;
        }
        if (submitUrb(ctx, index) < 0) {
            break;
        }
    }

    ctx->vm->DetachCurrentThread();
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_wlzw_toolbox_uvc_UvcIsoStream_nativeStart(JNIEnv* env, jobject /*thiz*/,
                                                   jint fd, jint ep, jint packetSize,
                                                   jint packetsPerUrb, jint urbCount,
                                                   jint kind, jint width, jint height,
                                                   jobject sink) {
    if (fd < 0 || packetSize <= 0 || packetsPerUrb <= 0 || sink == nullptr) {
        return 0;
    }
    Ctx* ctx = new Ctx();
    ctx->fd = dup(fd);
    if (ctx->fd < 0) {
        setError(ctx, "dup(fd) 失败", errno);
        delete ctx;
        return 0;
    }
    ctx->ep = ep;
    ctx->packetSize = packetSize;
    ctx->packets = packetsPerUrb > MAX_PACKETS_PER_URB ? MAX_PACKETS_PER_URB : packetsPerUrb;
    ctx->kind = kind;
    ctx->width = width;
    ctx->height = height;
    ctx->urbCount = urbCount <= 0 ? 1 : (urbCount > MAX_URBS ? MAX_URBS : urbCount);

    env->GetJavaVM(&ctx->vm);
    ctx->sink = env->NewGlobalRef(sink);
    jclass cls = env->GetObjectClass(sink);
    ctx->onFrame = env->GetMethodID(cls, "onFrame", "([BI)V");
    if (ctx->sink == nullptr || ctx->onFrame == nullptr) {
        setError(ctx, "找不到回调方法 onFrame([BI)V", 0);
        close(ctx->fd);
        delete ctx;
        return 0;
    }

    size_t urbSize = sizeof(usbdevfs_urb) + ctx->packets * sizeof(usbdevfs_iso_packet_desc);
    int created = 0;
    for (int i = 0; i < ctx->urbCount; i++) {
        usbdevfs_urb* urb = static_cast<usbdevfs_urb*>(calloc(1, urbSize));
        uint8_t* buffer = static_cast<uint8_t*>(malloc((size_t) ctx->packetSize * ctx->packets));
        if (urb == nullptr || buffer == nullptr) {
            free(urb);
            free(buffer);
            break;
        }
        urb->type = USBDEVFS_URB_TYPE_ISO;
        urb->endpoint = (unsigned char) ep;
        urb->flags = USBDEVFS_URB_ISO_ASAP;
        urb->buffer = buffer;
        urb->buffer_length = ctx->packetSize * ctx->packets;
        urb->number_of_packets = ctx->packets;
        ctx->urbs[i] = urb;
        ctx->buffers[i] = buffer;
        created++;
        if (submitUrb(ctx, i) < 0) {
            break;
        }
    }
    ctx->urbCount = created;

    if (created == 0) {
        setError(ctx, "等时 URB 创建/提交失败", errno);
        close(ctx->fd);
        env->DeleteGlobalRef(ctx->sink);
        delete ctx;
        return 0;
    }

    LOGI("iso start ep=0x%x packet=%d packets=%d urbs=%d", ep, ctx->packetSize,
         ctx->packets, ctx->urbCount);
    ctx->thread = std::thread(runLoop, ctx);
    return reinterpret_cast<jlong>(ctx);
}

extern "C" JNIEXPORT void JNICALL
Java_com_wlzw_toolbox_uvc_UvcIsoStream_nativeStop(JNIEnv* env, jobject /*thiz*/, jlong handle) {
    Ctx* ctx = reinterpret_cast<Ctx*>(handle);
    if (ctx == nullptr) {
        return;
    }
    clearUrbs(ctx);
    if (ctx->thread.joinable()) {
        ctx->thread.join();
    }
    // 等内核把未完成的 URB 全部回收，避免释放仍被 HCD 引用的 buffer（会直接崩溃）
    int remaining = ctx->urbCount;
    for (int spin = 0; spin < 200 && remaining > 0; spin++) {
        usbdevfs_urb* done = nullptr;
        if (ioctl(ctx->fd, USBDEVFS_REAPURBNDELAY, &done) == 0 && done != nullptr) {
            int index = (int) reinterpret_cast<intptr_t>(done->usercontext);
            if (index >= 0 && index < ctx->urbCount) {
                remaining--;
            }
        } else {
            usleep(1000);
        }
    }
    for (int i = 0; i < ctx->urbCount; i++) {
        free(ctx->urbs[i]);
        free(ctx->buffers[i]);
    }
    if (ctx->fd >= 0) {
        close(ctx->fd);
    }
    if (ctx->sink != nullptr) {
        env->DeleteGlobalRef(ctx->sink);
    }
    delete ctx;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_wlzw_toolbox_uvc_UvcIsoStream_nativeFirstHex(JNIEnv* env, jobject /*thiz*/,
                                                      jlong handle) {
    Ctx* ctx = reinterpret_cast<Ctx*>(handle);
    if (ctx == nullptr) {
        return nullptr;
    }
    char buf[64] = {0};
    int n = 0;
    for (int i = 0; i < ctx->firstHexLen && n < (int) sizeof(buf) - 4; i++) {
        n += snprintf(buf + n, sizeof(buf) - (size_t) n, "%02x ", ctx->firstHex[i]);
    }
    return env->NewStringUTF(buf);
}

extern "C" JNIEXPORT void JNICALL
Java_com_wlzw_toolbox_uvc_UvcIsoStream_nativeCounters(JNIEnv* env, jobject /*thiz*/,
                                                      jlong handle, jlongArray out) {
    Ctx* ctx = reinterpret_cast<Ctx*>(handle);
    if (ctx == nullptr || out == nullptr) {
        return;
    }
    jlong values[5];
    values[0] = ctx->payloads.load(std::memory_order_relaxed);
    values[1] = ctx->bytes.load(std::memory_order_relaxed);
    values[2] = ctx->frames.load(std::memory_order_relaxed);
    values[3] = ctx->urbErrors.load(std::memory_order_relaxed);
    values[4] = ctx->badFrames.load(std::memory_order_relaxed);
    env->SetLongArrayRegion(out, 0, 5, values);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_wlzw_toolbox_uvc_UvcIsoStream_nativeLastError(JNIEnv* env, jobject /*thiz*/,
                                                       jlong handle) {
    Ctx* ctx = reinterpret_cast<Ctx*>(handle);
    if (ctx == nullptr || ctx->lastError[0] == 0) {
        return env->NewStringUTF("");
    }
    return env->NewStringUTF(ctx->lastError);
}
