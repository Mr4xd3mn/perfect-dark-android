#include <PR/ultratypes.h>
#include <stdio.h>
#include <SDL.h>
#include "platform.h"
#include "config.h"
#include "audio.h"
#include "system.h"

static SDL_AudioDeviceID dev;
static const s16 *nextBuf;
static u32 nextSize = 0;

static s32 bufferSize = 512;
static s32 queueLimit = 8192;
#ifdef __ANDROID__
/* 1 = OpenSL ES (default), 2 = AAudio, 3 = Android (AudioTrack). */
static s32 audioDriverPref = 1;
/* Read by the launcher activity (SDLActivity) before the window is created.
   Registered here so configSave() keeps it instead of dropping the key. */
static s32 androidOrientationPref = 0;
#endif

static SDL_AudioDeviceID audioOpenDevice(SDL_AudioSpec *have)
{
	SDL_AudioSpec want;
	SDL_zero(want);
	want.freq = 22020; // TODO: this might cause trouble for some platforms
	want.format = AUDIO_S16SYS;
	want.channels = 2;
	want.samples = bufferSize;
	want.callback = NULL;

	return SDL_OpenAudioDevice(NULL, 0, &want, have, 0);
}

s32 audioInit(void)
{
	SDL_AudioSpec have;

#ifdef __ANDROID__
	/*
	 * SDL's AAudio driver writes buffers with a 1 ms timeout and drops
	 * whatever does not fit, which comes out as crackling on some devices
	 * (the Retroid Pocket 6, for one). The OpenSL ES driver queues buffers
	 * and waits for each one to finish instead, so nothing is dropped, so
	 * it is the default here. The launcher's settings can pick another
	 * driver (Android.AudioDriver in pd.ini); if the chosen one cannot be
	 * initialised or cannot open a device, fall back to SDL's default
	 * driver order.
	 */
	const char *driverName = "openslES";
	if (audioDriverPref == 2) {
		driverName = "AAudio";
	} else if (audioDriverPref == 3) {
		driverName = "android";
	}
	if (SDL_AudioInit(driverName) != 0) {
		sysLogPrintf(LOG_WARNING, "%s audio driver unavailable (%s), using the default driver", driverName, SDL_GetError());
		if (SDL_InitSubSystem(SDL_INIT_AUDIO) != 0) {
			sysLogPrintf(LOG_ERROR, "SDL audio init error: %s", SDL_GetError());
			return -1;
		}
	}
#else
	if (SDL_InitSubSystem(SDL_INIT_AUDIO) != 0) {
		sysLogPrintf(LOG_ERROR, "SDL audio init error: %s", SDL_GetError());
		return -1;
	}
#endif

	nextBuf = NULL;

	dev = audioOpenDevice(&have);
#ifdef __ANDROID__
	if (dev == 0) {
		/* The preferred driver could not open a device; try the default one. */
		sysLogPrintf(LOG_WARNING, "opening audio with %s failed (%s), retrying with the default driver",
			SDL_GetCurrentAudioDriver(), SDL_GetError());
		SDL_AudioQuit();
		if (SDL_InitSubSystem(SDL_INIT_AUDIO) == 0) {
			dev = audioOpenDevice(&have);
		}
	}
#endif
	if (dev == 0) {
		sysLogPrintf(LOG_ERROR, "SDL_OpenAudio error: %s", SDL_GetError());
		return -1;
	}

	sysLogPrintf(LOG_NOTE, "audio: driver %s, %d Hz, %d channels, %d samples",
		SDL_GetCurrentAudioDriver(), have.freq, have.channels, have.samples);

	SDL_PauseAudioDevice(dev, 0);

	return 0;
}

s32 audioGetBytesBuffered(void)
{
	return SDL_GetQueuedAudioSize(dev);
}

s32 audioGetSamplesBuffered(void)
{
	return audioGetBytesBuffered() / 4;
}

void audioSetNextBuffer(const s16 *buf, u32 len)
{
	nextBuf = buf;
	nextSize = len;
}

void audioEndFrame(void)
{
	if (nextBuf && nextSize) {
		if (audioGetSamplesBuffered() < queueLimit) {
			SDL_QueueAudio(dev, nextBuf, nextSize);
		}
		nextBuf = NULL;
		nextSize = 0;
	}
}

PD_CONSTRUCTOR static void audioConfigInit(void)
{
	configRegisterInt("Audio.BufferSize", &bufferSize, 0, 1 * 1024 * 1024);
	configRegisterInt("Audio.QueueLimit", &queueLimit, 0, 1 * 1024 * 1024);
#ifdef __ANDROID__
	configRegisterInt("Android.AudioDriver", &audioDriverPref, 0, 3);
	configRegisterInt("Android.Orientation", &androidOrientationPref, 0, 2);
#endif
}
