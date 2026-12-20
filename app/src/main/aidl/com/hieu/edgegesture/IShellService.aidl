package com.hieu.edgegesture;

interface IShellService {
    boolean exec(String command) = 1;
    void destroy() = 16777114;
}
