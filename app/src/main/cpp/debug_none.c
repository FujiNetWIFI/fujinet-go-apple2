/*
 * debug_none -- the debugger's side of the session, in an app without one.
 *
 * Copyright (C) 2026 Thomas Cherryhomes
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#include <stddef.h>

#include "session_internal.h"
#include "sptrace.h"
#include "apple2debug.h"

apple2debug *apple2debug_create(apple2session *s) { (void)s; return NULL; }
void apple2debug_destroy(apple2debug *d) { (void)d; }
int  apple2debug_session_frame(apple2session *s) { (void)s; return 0; }
void apple2debug_core_started(apple2debug *d) { (void)d; }
void apple2debug_core_gone(apple2debug *d) { (void)d; }
void apple2debug_resume_for_stop(apple2debug *d) { (void)d; }
void apple2debug_stop(apple2debug *d) { (void)d; }

/* The session wants one; nobody reads it. */
static char s_no_trace;
sptrace *sptrace_new(void) { return (sptrace *)&s_no_trace; }
void sptrace_free(sptrace *t) { (void)t; }
void sptrace_feed(sptrace *t, int kind, uint8_t seq, const uint8_t *buf, size_t len)
{ (void)t; (void)kind; (void)seq; (void)buf; (void)len; }
int  apple2debug_symbols_load(apple2debug *d, const char *path, const char *table)
{ (void)d; (void)path; (void)table; return 0; }
