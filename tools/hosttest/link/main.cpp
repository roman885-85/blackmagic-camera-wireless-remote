#include <arpa/inet.h>
#include <sys/time.h>
inline void xTaskCreatePinnedToCore(void (*f)(void*), const char*, int, void*, int, void*, int);
#define strlcpy strlcpy
#include "link_test.cpp"
inline void xTaskCreatePinnedToCore(void (*f)(void*), const char*, int, void*, int, void*, int) { std::thread(f, nullptr).detach(); }
int main() { linkBegin(); char l[64]; while (fgets(l, sizeof l, stdin)) { printf("%d %s\n", g_run, g_log.c_str()); g_log.clear(); if (l[0] == 'z') { g_seq = 0; g_run = -1; } fflush(stdout); } }
