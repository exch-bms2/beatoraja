# Presses one key at a fixed interval, for the sweep charts of docs/judge-sweep-measurement.md.
# Start the chart, then press F8 to start and F9 to stop. Run it with the same privileges as the player.
#   powershell -ExecutionPolicy Bypass -File metronome.ps1 -ScanCode 0x2F
param(
    [Parameter(Mandatory = $true)][int]$ScanCode,   # Keyboard scan code of the key assigned to key 7, e.g. 0x2F for V
    [double]$IntervalMs = 600,
    [double]$HoldMs = 40
)
Add-Type -TypeDefinition @'
using System;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Threading;

public static class Metronome {
    [DllImport("user32.dll")] static extern void keybd_event(byte vk, byte scan, uint flags, UIntPtr extra);
    [DllImport("user32.dll")] static extern uint MapVirtualKey(uint code, uint type);
    [DllImport("user32.dll")] static extern short GetAsyncKeyState(int vk);
    [DllImport("winmm.dll")] static extern uint timeBeginPeriod(uint ms);
    [DllImport("winmm.dll")] static extern uint timeEndPeriod(uint ms);
    const uint KeyUp = 2, UseScanCode = 8;

    static bool Down(int vk) { return (GetAsyncKeyState(vk) & 0x8000) != 0; }

    // Sleeps until shortly before the time and then spins, because a sleep alone is off by a millisecond or more.
    static bool WaitUntil(Stopwatch watch, double ms) {
        while (true) {
            double left = ms - watch.Elapsed.TotalMilliseconds;
            if (left <= 0) return true;
            if (left > 5) {
                if (Down(0x78)) return false;
                Thread.Sleep(1);
            }
        }
    }

    public static void Run(int scanCode, double intervalMs, double holdMs) {
        byte scan = (byte) scanCode, vk = (byte) MapVirtualKey((uint) scanCode, 1);
        timeBeginPeriod(1);
        Thread.CurrentThread.Priority = ThreadPriority.Highest;
        try {
            while (!Down(0x77)) Thread.Sleep(10);
            var watch = Stopwatch.StartNew();
            double worst = 0;
            int presses = 0;
            for (; WaitUntil(watch, presses * intervalMs); presses++) {
                keybd_event(vk, scan, UseScanCode, UIntPtr.Zero);
                worst = Math.Max(worst, watch.Elapsed.TotalMilliseconds - presses * intervalMs);
                WaitUntil(watch, presses * intervalMs + holdMs);
                keybd_event(vk, scan, UseScanCode | KeyUp, UIntPtr.Zero);
            }
            Console.WriteLine("{0} presses, latest by {1:F2} ms", presses, worst);
        } finally {
            timeEndPeriod(1);
        }
    }
}
'@
Write-Host "F8: start, F9: stop"
[Metronome]::Run($ScanCode, $IntervalMs, $HoldMs)
