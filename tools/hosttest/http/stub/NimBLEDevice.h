#pragma once
struct NScan { void stop() {} }; struct NimBLEDevice { static NScan* getScan() { static NScan s; return &s; } };
