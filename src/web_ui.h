#pragma once

const char* resetReasonText();       // причина останнього перезапуску (для журналу й /api/diag)

void webBegin();
void webLoop();
