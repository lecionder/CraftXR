/* libffi configuration for Android / aarch64 (bionic), written for CraftXR's LWJGL build.
 * Replaces the autoconf-generated fficonfig.h; values match an aarch64-linux-android target. */
#ifndef CRAFTXR_FFICONFIG_H
#define CRAFTXR_FFICONFIG_H

#define STDC_HEADERS 1
#define HAVE_ALLOCA_H 1
#define HAVE_DLFCN_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_MEMCPY 1
#define HAVE_MEMORY_H 1
#define HAVE_MMAP 1
#define HAVE_MMAP_ANON 1
#define HAVE_MMAP_DEV_ZERO 1
#define HAVE_MMAP_FILE 1
#define HAVE_STDINT_H 1
#define HAVE_STDLIB_H 1
#define HAVE_STRINGS_H 1
#define HAVE_STRING_H 1
#define HAVE_SYS_MMAN_H 1
#define HAVE_SYS_STAT_H 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_UNISTD_H 1
#define HAVE_AS_CFI_PSEUDO_OP 1
#define HAVE_HIDDEN_VISIBILITY_ATTRIBUTE 1
#define HAVE_RO_EH_FRAME 1
#define EH_FRAME_FLAGS "a"
#define SIZEOF_DOUBLE 8
#define SIZEOF_LONG_DOUBLE 16
#define SIZEOF_SIZE_T 8

/* Closures: with FFI_MMAP_EXEC_WRIT 0 libffi would take closures from malloc(), which is not
 * executable on Android (SEGV_ACCERR on the first upcall). With 1, closures.c's dlmalloc gets its
 * memory from an anonymous read-write-execute mmap (no SELinux/PaX probing on __ANDROID__), the
 * same kind of mapping HotSpot's JIT code cache uses in this process. */
#define FFI_MMAP_EXEC_WRIT 1

#ifdef HAVE_HIDDEN_VISIBILITY_ATTRIBUTE
#ifdef LIBFFI_ASM
#define FFI_HIDDEN(name) .hidden name
#else
#define FFI_HIDDEN __attribute__ ((visibility ("hidden")))
#endif
#else
#ifdef LIBFFI_ASM
#define FFI_HIDDEN(name)
#else
#define FFI_HIDDEN
#endif
#endif

#endif
