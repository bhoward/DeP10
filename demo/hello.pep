; How to run
;   OS:      Pep/10 full operating system (the default). Assemble as "Pep/10 User
;            Program"; the program ends with RET, which returns to the OS.
;   Fancy:   not needed.
;   Terminal: asm -s hello.pep -o a.pepo
;             run a.pepo

         @STRO message,d
         RET
message: .ASCII "Hello World\n\0"