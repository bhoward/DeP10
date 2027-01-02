Generate resources with

```
asm -s data/pep10os.pep --sys -o src/main/resources/pep10os.pepo -x src/main/resources/pep10os.peph -l src/main/resources/pep10os.pepl
asm -s data/pep10baremetal.pep --sys -o src/main/resources/pep10baremetal.pepo -x src/main/resources/pep10baremetal.peph -l src/main/resources/pep10baremetal.pepl
asm -s data/pep10forth.pep data/forthmacro.pep --sys -o src/main/resources/pep10forth.pepo -x src/main/resources/pep10forth.peph -l src/main/resources/pep10forth.pepl
asm -s data/dep10baremetal.pep --sys --fancy -o src/main/resources/dep10baremetal.pepo -x src/main/resources/dep10baremetal.peph -l src/main/resources/dep10baremetal.pepl
```