#include <Limelight.h>

#include <jni.h>
#include <android/log.h>

#include <arpa/inet.h>
#include <string.h>
#include <opus.h>

#include "minisdl.h"
#include "controller_type.h"
#include "controller_list.h"

enum { MIC_FRAME_SAMPLES = 960, MIC_ENCODED_CAPACITY = 512 };

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_canSendMicrophone(JNIEnv *env, jclass clazz) {
    return LiCanSendMicrophone() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_createMicrophoneEncoder(JNIEnv *env, jclass clazz) {
    OpusEncoder *encoder = opus_encoder_create(48000, 1, OPUS_APPLICATION_VOIP, NULL);
    if (encoder != NULL) {
        opus_encoder_ctl(encoder, OPUS_SET_BITRATE(24000));
    }
    return (jlong)(intptr_t)encoder;
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_destroyMicrophoneEncoder(JNIEnv *env, jclass clazz, jlong handle) {
    if (handle != 0) {
        opus_encoder_destroy((OpusEncoder *)(intptr_t)handle);
    }
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMicrophoneFrame(JNIEnv *env, jclass clazz,
        jlong handle, jshortArray samples, jint gain, jint sequence, jint timestamp) {
    if (handle == 0 || samples == NULL || (*env)->GetArrayLength(env, samples) != MIC_FRAME_SAMPLES ||
        gain < 0 || gain > 300) {
        return -1;
    }
    jshort pcm[MIC_FRAME_SAMPLES];
    (*env)->GetShortArrayRegion(env, samples, 0, MIC_FRAME_SAMPLES, pcm);
    if ((*env)->ExceptionCheck(env)) {
        return -1;
    }
    for (int i = 0; i < MIC_FRAME_SAMPLES; i++) {
        int amplified = pcm[i] * gain / 100;
        pcm[i] = amplified > INT16_MAX ? INT16_MAX : amplified < INT16_MIN ? INT16_MIN : amplified;
    }
    unsigned char encoded[MIC_ENCODED_CAPACITY];
    int length = opus_encode((OpusEncoder *)(intptr_t)handle, pcm, MIC_FRAME_SAMPLES, encoded, sizeof(encoded));
    if (length <= 0) {
        return -1;
    }
    return LiSendMicrophoneFrame((uint16_t)sequence, (uint32_t)timestamp, encoded, (size_t)length);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseMove(JNIEnv *env, jclass clazz, jshort deltaX, jshort deltaY) {
    LiSendMouseMoveEvent(deltaX, deltaY);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMousePosition(JNIEnv *env, jclass clazz,
        jshort x, jshort y, jshort referenceWidth, jshort referenceHeight) {
    LiSendMousePositionEvent(x, y, referenceWidth, referenceHeight);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseMoveAsMousePosition(JNIEnv *env, jclass clazz,
        jshort deltaX, jshort deltaY, jshort referenceWidth, jshort referenceHeight) {
    LiSendMouseMoveAsMousePositionEvent(deltaX, deltaY, referenceWidth, referenceHeight);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseButton(JNIEnv *env, jclass clazz, jbyte buttonEvent, jbyte mouseButton) {
    LiSendMouseButtonEvent(buttonEvent, mouseButton);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMultiControllerInput(JNIEnv *env, jclass clazz, jshort controllerNumber,
                                                           jshort activeGamepadMask, jint buttonFlags,
                                                           jbyte leftTrigger, jbyte rightTrigger,
                                                           jshort leftStickX, jshort leftStickY,
                                                           jshort rightStickX, jshort rightStickY) {
    LiSendMultiControllerEvent(controllerNumber, activeGamepadMask, buttonFlags,
        leftTrigger, rightTrigger, leftStickX, leftStickY, rightStickX, rightStickY);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendTouchEvent(JNIEnv *env, jclass clazz,
                                                          jbyte eventType, jint pointerId,
                                                          jfloat x, jfloat y, jfloat pressureOrDistance,
                                                          jfloat contactAreaMajor, jfloat contactAreaMinor,
                                                          jshort rotation) {
    return LiSendTouchEvent(eventType, pointerId, x, y, pressureOrDistance,
                            contactAreaMajor, contactAreaMinor, rotation);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendTouchFrame(JNIEnv *env, jclass clazz,
                                                          jbyte frameKind, jint generation, jint timestampUs,
                                                          jint contactCount, jintArray pointerIds,
                                                          jbyteArray states, jshortArray rotations,
                                                          jfloatArray xs, jfloatArray ys,
                                                          jfloatArray pressures, jfloatArray areaMajors,
                                                          jfloatArray areaMinors) {
    LI_TOUCH_FRAME_CONTACT contacts[LI_TOUCH_FRAME_MAX_CONTACTS];
    jint idsBuf[LI_TOUCH_FRAME_MAX_CONTACTS];
    jbyte statesBuf[LI_TOUCH_FRAME_MAX_CONTACTS];
    jshort rotBuf[LI_TOUCH_FRAME_MAX_CONTACTS];
    jfloat xBuf[LI_TOUCH_FRAME_MAX_CONTACTS];
    jfloat yBuf[LI_TOUCH_FRAME_MAX_CONTACTS];
    jfloat pressureBuf[LI_TOUCH_FRAME_MAX_CONTACTS];
    jfloat majorBuf[LI_TOUCH_FRAME_MAX_CONTACTS];
    jfloat minorBuf[LI_TOUCH_FRAME_MAX_CONTACTS];
    int i;

    if (contactCount < 0 || contactCount > LI_TOUCH_FRAME_MAX_CONTACTS) {
        return -3;
    }

    if (contactCount > 0) {
        if (!pointerIds || !states || !rotations || !xs || !ys || !pressures || !areaMajors || !areaMinors) {
            return -3;
        }
        if ((*env)->GetArrayLength(env, pointerIds) < contactCount ||
            (*env)->GetArrayLength(env, states) < contactCount ||
            (*env)->GetArrayLength(env, rotations) < contactCount ||
            (*env)->GetArrayLength(env, xs) < contactCount ||
            (*env)->GetArrayLength(env, ys) < contactCount ||
            (*env)->GetArrayLength(env, pressures) < contactCount ||
            (*env)->GetArrayLength(env, areaMajors) < contactCount ||
            (*env)->GetArrayLength(env, areaMinors) < contactCount) {
            return -3;
        }

        (*env)->GetIntArrayRegion(env, pointerIds, 0, contactCount, idsBuf);
        (*env)->GetByteArrayRegion(env, states, 0, contactCount, statesBuf);
        (*env)->GetShortArrayRegion(env, rotations, 0, contactCount, rotBuf);
        (*env)->GetFloatArrayRegion(env, xs, 0, contactCount, xBuf);
        (*env)->GetFloatArrayRegion(env, ys, 0, contactCount, yBuf);
        (*env)->GetFloatArrayRegion(env, pressures, 0, contactCount, pressureBuf);
        (*env)->GetFloatArrayRegion(env, areaMajors, 0, contactCount, majorBuf);
        (*env)->GetFloatArrayRegion(env, areaMinors, 0, contactCount, minorBuf);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
            return -3;
        }

        for (i = 0; i < contactCount; i++) {
            contacts[i].pointerId = (uint32_t)idsBuf[i];
            contacts[i].state = (uint8_t)statesBuf[i];
            contacts[i].rotation = (uint16_t)rotBuf[i];
            contacts[i].x = xBuf[i];
            contacts[i].y = yBuf[i];
            contacts[i].pressureOrDistance = pressureBuf[i];
            contacts[i].contactAreaMajor = majorBuf[i];
            contacts[i].contactAreaMinor = minorBuf[i];
        }
    }

    return LiSendTouchFrameEvent((uint8_t)frameKind, (uint32_t)generation, (uint32_t)timestampUs,
                                 contactCount > 0 ? contacts : NULL, (uint8_t)contactCount);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendPenEvent(JNIEnv *env, jclass clazz, jbyte eventType,
                                                        jbyte toolType, jbyte penButtons,
                                                        jfloat x, jfloat y, jfloat pressureOrDistance,
                                                        jfloat contactAreaMajor, jfloat contactAreaMinor,
                                                        jshort rotation, jbyte tilt) {
    return LiSendPenEvent(eventType, toolType, penButtons, x, y, pressureOrDistance,
                          contactAreaMajor, contactAreaMinor, rotation, tilt);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendControllerArrivalEvent(JNIEnv *env, jclass clazz,
                                                                      jbyte controllerNumber,
                                                                      jshort activeGamepadMask,
                                                                      jbyte type,
                                                                      jint supportedButtonFlags,
                                                                      jshort capabilities) {
    return LiSendControllerArrivalEvent(controllerNumber, activeGamepadMask, type, supportedButtonFlags, capabilities);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendControllerTouchEvent(JNIEnv *env, jclass clazz,
                                                                    jbyte controllerNumber,
                                                                    jbyte eventType,
                                                                    jint pointerId, jfloat x,
                                                                    jfloat y, jfloat pressure) {
    return LiSendControllerTouchEvent(controllerNumber, eventType, pointerId, x, y, pressure);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendControllerMotionEvent(JNIEnv *env, jclass clazz,
                                                                     jbyte controllerNumber,
                                                                     jbyte motionType, jfloat x,
                                                                     jfloat y, jfloat z) {
    return LiSendControllerMotionEvent(controllerNumber, motionType, x, y, z);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendControllerBatteryEvent(JNIEnv *env, jclass clazz,
                                                                      jbyte controllerNumber,
                                                                      jbyte batteryState,
                                                                      jbyte batteryPercentage) {
    return LiSendControllerBatteryEvent(controllerNumber, batteryState, batteryPercentage);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendKeyboardInput(JNIEnv *env, jclass clazz, jshort keyCode, jbyte keyAction, jbyte modifiers, jbyte flags) {
    LiSendKeyboardEvent2(keyCode, keyAction, modifiers, flags);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseHighResScroll(JNIEnv *env, jclass clazz, jshort scrollAmount) {
    LiSendHighResScrollEvent(scrollAmount);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendMouseHighResHScroll(JNIEnv *env, jclass clazz, jshort scrollAmount) {
    LiSendHighResHScrollEvent(scrollAmount);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendUtf8TextBytes(JNIEnv *env, jclass clazz, jbyteArray text) {
    jbyte* utf8Text = (*env)->GetByteArrayElements(env, text, NULL);
    if (utf8Text == NULL) {
        return;
    }

    LiSendUtf8TextEvent((const char*)utf8Text, (*env)->GetArrayLength(env, text));
    (*env)->ReleaseByteArrayElements(env, text, utf8Text, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_stopConnection(JNIEnv *env, jclass clazz) {
    LiStopConnection();
}

JNIEXPORT void JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_interruptConnection(JNIEnv *env, jclass clazz) {
    LiInterruptConnection();
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getStageName(JNIEnv *env, jclass clazz, jint stage) {
    return (*env)->NewStringUTF(env, LiGetStageName(stage));
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_findExternalAddressIP4(JNIEnv *env, jclass clazz, jstring stunHostName, jint stunPort) {
    int err;
    struct in_addr wanAddr;
    const char* stunHostNameStr = (*env)->GetStringUTFChars(env, stunHostName, NULL);

    err = LiFindExternalAddressIP4(stunHostNameStr, stunPort, &wanAddr.s_addr);
    (*env)->ReleaseStringUTFChars(env, stunHostName, stunHostNameStr);

    if (err == 0) {
        char addrStr[INET_ADDRSTRLEN];

        inet_ntop(AF_INET, &wanAddr, addrStr, sizeof(addrStr));

        __android_log_print(ANDROID_LOG_INFO, "moonlight-common-c", "Resolved WAN address to %s", addrStr);

        return (*env)->NewStringUTF(env, addrStr);
    }
    else {
        __android_log_print(ANDROID_LOG_ERROR, "moonlight-common-c", "STUN failed to get WAN address: %d", err);
        return NULL;
    }
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getPendingAudioDuration(JNIEnv *env, jclass clazz) {
    return LiGetPendingAudioDuration();
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getPendingVideoFrames(JNIEnv *env, jclass clazz) {
    return LiGetPendingVideoFrames();
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_testClientConnectivity(JNIEnv *env, jclass clazz, jstring testServerHostName, jint referencePort, jint testFlags) {
    int ret;
    const char* testServerHostNameStr = (*env)->GetStringUTFChars(env, testServerHostName, NULL);

    ret = LiTestClientConnectivity(testServerHostNameStr, (unsigned short)referencePort, testFlags);

    (*env)->ReleaseStringUTFChars(env, testServerHostName, testServerHostNameStr);

    return ret;
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getPortFlagsFromStage(JNIEnv *env, jclass clazz, jint stage) {
    return LiGetPortFlagsFromStage(stage);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getPortFlagsFromTerminationErrorCode(JNIEnv *env, jclass clazz, jint errorCode) {
    return LiGetPortFlagsFromTerminationErrorCode(errorCode);
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_stringifyPortFlags(JNIEnv *env, jclass clazz, jint portFlags, jstring separator) {
    const char* separatorStr = (*env)->GetStringUTFChars(env, separator, NULL);
    char outputBuffer[512];

    LiStringifyPortFlags(portFlags, separatorStr, outputBuffer, sizeof(outputBuffer));

    (*env)->ReleaseStringUTFChars(env, separator, separatorStr);
    return (*env)->NewStringUTF(env, outputBuffer);
}

JNIEXPORT jlong JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getEstimatedRttInfo(JNIEnv *env, jclass clazz) {
    uint32_t rtt, variance;

    if (!LiGetEstimatedRttInfo(&rtt, &variance)) {
        return -1;
    }

    return ((uint64_t)rtt << 32U) | variance;
}

JNIEXPORT jstring JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getLaunchUrlQueryParameters(JNIEnv *env, jclass clazz) {
    return (*env)->NewStringUTF(env, LiGetLaunchUrlQueryParameters());
}

JNIEXPORT jbyte JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_guessControllerType(JNIEnv *env, jclass clazz, jint vendorId, jint productId) {
    unsigned int unDeviceID = MAKE_CONTROLLER_ID(vendorId, productId);
    for (int i = 0; i < sizeof(arrControllers) / sizeof(arrControllers[0]); i++) {
        if (unDeviceID == arrControllers[i].m_unDeviceID) {
            switch (arrControllers[i].m_eControllerType) {
                case k_eControllerType_XBox360Controller:
                case k_eControllerType_XBoxOneController:
                    return LI_CTYPE_XBOX;

                case k_eControllerType_PS3Controller:
                case k_eControllerType_PS4Controller:
                case k_eControllerType_PS5Controller:
                    return LI_CTYPE_PS;

                case k_eControllerType_WiiController:
                case k_eControllerType_SwitchProController:
                case k_eControllerType_SwitchJoyConLeft:
                case k_eControllerType_SwitchJoyConRight:
                case k_eControllerType_SwitchJoyConPair:
                case k_eControllerType_SwitchInputOnlyController:
                    return LI_CTYPE_NINTENDO;

                default:
                    return LI_CTYPE_UNKNOWN;
            }
        }
    }
    return LI_CTYPE_UNKNOWN;
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_guessControllerHasPaddles(JNIEnv *env, jclass clazz, jint vendorId, jint productId) {
    // Xbox Elite and DualSense Edge controllers have paddles
    return SDL_IsJoystickXboxOneElite(vendorId, productId) || SDL_IsJoystickDualSenseEdge(vendorId, productId);
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_guessControllerHasShareButton(JNIEnv *env, jclass clazz, jint vendorId, jint productId) {
    // Xbox Elite and DualSense Edge controllers have paddles
    return SDL_IsJoystickXboxSeriesX(vendorId, productId);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_getHostFeatureFlags(JNIEnv *env, jclass clazz) {
    return (jint)LiGetHostFeatureFlags();
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendLocalCursorMode(JNIEnv *env, jclass clazz, jboolean enabled) {
    return (jint)LiSendLocalCursorMode(enabled != JNI_FALSE);
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendClipboardSyncMode(JNIEnv *env, jclass clazz, jboolean enabled) {
    return (jint)LiSendClipboardSyncMode(enabled != JNI_FALSE);
}

JNIEXPORT jboolean JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_canUseWebRtcMicrophone(JNIEnv *env, jclass clazz) {
    return LiCanUseWebRtcMicrophone() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_limelight_nvstream_jni_MoonBridge_sendWebRtcMicSignal(JNIEnv *env, jclass clazz, jbyteArray jsonBytes) {
    if (jsonBytes == NULL) {
        return -1;
    }

    jsize len = (*env)->GetArrayLength(env, jsonBytes);
    if (len <= 0) {
        return -1;
    }

    jbyte *bytes = (*env)->GetByteArrayElements(env, jsonBytes, NULL);
    if (bytes == NULL) {
        return -1;
    }

    int ret = LiSendWebRtcMicSignal((const char *)bytes, (size_t)len);
    (*env)->ReleaseByteArrayElements(env, jsonBytes, bytes, JNI_ABORT);
    return (jint)ret;
}
