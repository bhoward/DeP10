         .SECTION "stack", "rwz"
bmRAM:   .BLOCK  2
;
;******* Real Time Clock
         .SECTION "clock", "rw"
         .ORG    0xFF00
         .EXPORT clkCnt
clkCnt:  .BLOCK  8           ;64-bit tick count (read-only)
         .EXPORT clkCmp
clkCmp:  .BLOCK  4           ;32-bit compare value (read-write)
         .EXPORT clkCtl
clkCtl:  .BLOCK  1           ;control byte (read-write)
                             ;bit 0=enable clock, bit 1=enable interrupt
         .EXPORT clkSt
clkSt:   .BLOCK  1           ;status byte (read-only)
                             ;bit 0=enabled & count>=compare (low 32 bits)
;
;******* Countdown Timer
         .SECTION "timer", "rw"
         .ORG    0xFF10
         .EXPORT tmrCnt
tmrCnt:  .BLOCK  2           ;16-bit remaining count (read-write)
                             ;disabled when zero
         .EXPORT tmrSt
tmrSt:   .BLOCK  1           ;status byte (read-only)
                             ;bit 0=count reached zero
;
;******* Memory-Management Unit
         .SECTION "mmu", "rw"
         .ORG    0xFF20
         .EXPORT mmuTbl
mmuTbl:  .BLOCK  2           ;address of page/protection table
         .EXPORT mmuFault
mmuFault:.BLOCK  2           ;virtual address of last fault (read-only)
         .EXPORT mmuCtl
mmuCtl:  .BLOCK  1           ;control byte (0=off, 1=protect, 2=translate)
         .EXPORT mmuSt
mmuSt:   .BLOCK  1           ;status byte (read-only)
                             ;0=no fault, 1=read, 2=write, 3=execute fault
;
;******* Random-Number Generator
         .SECTION "random", "rw"
         .ORG    0xFF40
         .EXPORT rndData
rndData: .BLOCK  2           ;random word (read-only)
         .EXPORT rndSeed
rndSeed: .BLOCK  2           ;seed word (write-only)
         .EXPORT rndSt
rndSt:   .BLOCK  1           ;status byte (read-only, always 1)
;
         .SECTION "text", "rx"
;
;******* Trap Handler
;While bare metal mode is not supposed to have a trap handler,
;failure to provide one could cause user-programs to enter an infinite loop.
;This trap handler will print out an error message before terminating execution.
trp:     LDWX    0,i         ;X <- 0
prntMore:LDBA    msg,x       ;Test next char
         BREQ    exitPrnt    ;If null then exit
         STBA    charOut,d   ;else print
         ADDX    1,i         ;X <- X + 1 for next character
         BR      prntMore
exitPrnt:LDWA    0xDEAD, i
         STBA    pwrOff, d
hang:    BR      hang
msg:     .ASCII "Cannot use system calls in bare metal mode\0"
;
         .ORG    0xFFF7
trpHnd:  .WORD  trp
initPC:  .WORD   0x0000
;
         .SECTION "memvec", "rw"
         .ORG    0xFFFB
initSP:  .WORD   bmRAM
         .INPUT  charIn
         .EXPORT charIn
charIn:  .BLOCK  1
         .OUTPUT charOut
         .EXPORT charOut
charOut: .BLOCK  1
         .OUTPUT pwrOff
         .EXPORT pwrOff
pwrOff:  .BLOCK  1
