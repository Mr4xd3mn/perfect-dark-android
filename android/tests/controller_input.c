#define SDL_MAIN_HANDLED
#include <SDL.h>
/* Supply deterministic hardware readings to the real controller sampler. */
static Sint16 axes[6];
static Sint16 testReadAxis(SDL_GameController *pad,SDL_GameControllerAxis axis) { return axes[axis]; }
static Uint8 testReadButton(SDL_GameController *pad,SDL_GameControllerButton button) { return 0; }
#define SDL_GameControllerGetAxis testReadAxis
#define SDL_GameControllerGetButton testReadButton
#ifndef INPUT_SOURCE
#define INPUT_SOURCE "../../port/src/input.c"
#endif
#include INPUT_SOURCE
#include <stdio.h>
/* Config registration does not participate in controller sampling. */
void configRegisterInt(const char *key,s32 *v,s32 min,s32 max) {}
void configRegisterFloat(const char *key,f32 *v,f32 min,f32 max) {}
void configRegisterString(const char *key,char *v,u32 max) {}
char *strFmt(const char *fmt,...) { return "test"; }
static f32 tx, ty;
static s32 menu, editor, enabled = 1, accept;
static u32 buttons;
void touchGetLeftStick(f32 *x,f32 *y) { *x=tx; *y=ty; }
u32 touchGetButtons(void) { return buttons; }
u32 touchGetTapButton(void) { return 0; }
s32 touchGetEditMode(void) { return editor; }
s32 touchGetEnabled(void) { return enabled; }
s32 touchIsInMenu(void) { return menu; }
s32 touchGetMenuAccept(void) { return accept; }
static int checks, failures;
#define CHECK(c,n) do { ++checks; if (!(c)) { ++failures; printf("FAIL: %s\n",n); } else printf("PASS: %s\n",n); } while(0)
static OSContPad readpad(void) { OSContPad p={0}; inputReadController(0,&p); return p; }
int main(void) {
 pads[0]=(SDL_GameController *)(uintptr_t)1;
 inputControllerSetSticksSwapped(0,1);
 axes[SDL_CONTROLLER_AXIS_RIGHTX]=24000;
 axes[SDL_CONTROLLER_AXIS_RIGHTY]=-24000;
 axes[SDL_CONTROLLER_AXIS_LEFTX]=-24000;
 axes[SDL_CONTROLLER_AXIS_LEFTY]=24000;
 OSContPad p=readpad();
 CHECK(p.stick_x>30 && p.stick_y>30,"right stick reaches PC aiming axes with idle touch");
 CHECK(p.rstick_x< -30 && p.rstick_y< -30,"left stick reaches PC movement axes");
 enabled=0;p=readpad();CHECK(p.stick_x>30 && p.stick_y>30,"aiming survives disabled touch");
 enabled=1;tx=.5f;ty=-.5f;buttons=Z_TRIG;p=readpad();
 CHECK(p.rstick_x==63 && p.rstick_y== -63,"active touch overrides movement");
 CHECK(p.stick_x>30 && p.stick_y>30,"touch movement preserves physical aiming");
 CHECK(p.button & Z_TRIG,"touch fire works");
 menu=1;tx=ty=0;buttons=0;p=readpad();
 CHECK(p.stick_x>30 && p.rstick_x< -30,"idle touch preserves physical sticks in menus");
 tx=-.5f;ty=.5f;accept=1;p=readpad();
 CHECK(p.stick_x== -63 && p.stick_y==63 && (p.button & CONT_A),"touch menu navigation and acceptance work");
 menu=0;editor=1;tx=ty=1;buttons=Z_TRIG;p=readpad();
 CHECK(p.stick_x>30 && p.rstick_x< -30 && !(p.button & Z_TRIG),"editor suppresses touch while preserving physical input");
 editor=0;tx=ty=0;buttons=0;inputControllerSetSticksSwapped(0,0);p=readpad();
 CHECK(p.stick_x< -30 && p.rstick_x>30,"explicit unswapped setting survives");
 pads[0]=NULL;tx=ty=.5f;buttons=Z_TRIG;p=readpad();
 CHECK(!p.stick_x && !p.stick_y && p.rstick_x==63 && p.rstick_y==63 && (p.button & Z_TRIG),"touch-only gameplay works without controller");
 tx=ty=0;buttons=0;p=readpad();
 CHECK(!p.stick_x && !p.stick_y && !p.rstick_x && !p.rstick_y && !p.button,"release leaves no stuck input");
 printf("%d checks, %d failures\n",checks,failures);return failures?1:0;
}
