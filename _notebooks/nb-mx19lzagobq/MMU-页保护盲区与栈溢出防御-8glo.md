---
id: nmxbeduis8glo
title: MMU 页保护盲区与栈溢出防御
summary: 剖析 MMU 按 4KB 页检查为何拦不住页内覆盖 ra，以及 ret2libc 劫持与 Canary/NX/ASLR 三层防线。
tags: [MMU, Stack Overflow, ret2libc, 系统安全]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mxbebqx0bhee
sourceThread: mxb82y1qqczf
sourceSelection: "为什么硬件和 OS 都拦不住溢出覆盖 ra？ 确实像你猜的——这是**硬件 MMU（Memory Management Unit，内存管理单元）**负责检测的，但 MMU 管内存权限的最小单位是 Page（内存页，通常 4 KB）。平时无限递归触发的 Stack Overflow（栈溢出），是把整块栈撑爆、撞到了栈底专门设成不可读写的 Guard Page（保护页），MMU 才会立刻报 **Page Fault（缺页异常）**让 OS 杀掉进程；"
createdAt: "2026-12-06T05:25:15.845Z"
updatedAt: "2026-12-06T05:25:15.845Z"
---

## 核心定位

解释硬件 **MMU（Memory Management Unit，内存管理单元）** 与操作系统为何拦不住 **Stack Buffer Overflow（栈缓冲区溢出）** 覆盖返回地址 `ra`，以及现代系统如何通过编译、硬件与 OS 三层协同补齐「页内越界」的保护盲区。

## 结构骨架

- **硬件检测边界（Page-Level Protection）**
  - `MMU 权限粒度` -> 以 **Page（内存页，通常 4 KB）** 为最小单位检查读 / 写 / 执行权限。
  - `Guard Page（保护页）` -> 栈底设置不可读写的隔离页；无限递归撑爆整块栈撞上它时，MMU 触发 **Page Fault（缺页异常）**，OS 立即终止进程。
- **页内越界与控制流劫持（ret2libc）**
  - `同页越界` -> 局部缓冲区 `buf` 与保存的返回地址 `ra` 位于**同一块合法可写栈页**；向 `buf` 越界写入几十字节在 MMU 眼里属于合法写栈，直接放行。
  - `劫持跳转` -> 函数返回时弹出被篡改的 `ra` 并执行 `jr`，CPU 跳转至 `libc` 中 `system()` 的虚拟地址。
  - `获取 Shell` -> 攻击者同步将参数寄存器（如 RISC-V 中的 `a0`）指向字符串 `"/bin/sh"`，`system()` 直接拉起交互式命令行，交出程序控制权。
- **现代三层协同防线**
  - `编译器层：Stack Canary（栈金丝雀）` -> 在 `buf` 与 `ra` 之间埋入随机暗号，函数返回前校验是否被踩坏。
  - `硬件层：NX（No-Execute，不可执行位）` -> 给栈等数据页标记禁止取指执行，防止在栈中直接注入并运行机器码。
  - `OS 层：ASLR（地址空间布局随机化）` -> 每次运行随机洗牌 `libc` 与代码/栈的虚拟地址，使攻击者无法写死 `system()` 地址。

## 关键权衡（Tradeoffs）

| 防护机制 | 实施层级 | 检查粒度 / 原理 | 主要拦截目标 | 局限与权衡 |
| --- | --- | --- | --- | --- |
| **Guard Page（保护页）** | 硬件 MMU + OS | 4 KB Page 级权限 | 栈整体耗尽（如无限递归） | 零额外指令开销，但看不见同一页内的局部越界 |
| **Stack Canary（栈金丝雀）** | 编译器 | 栈帧内 `buf` 与 `ra` 之间 | 连续溢出覆盖 `ra` | 补齐页内盲区，但引入少量栈读写与比对开销 |
| **NX（No-Execute）** | 硬件 MMU + OS | 4 KB Page 级执行权限 | 栈上直接执行注入代码 | 拦不住复用已有可执行代码（如 `libc` 的 `system()`） |
| **ASLR** | OS | 库与段的虚拟基址随机化 | 硬编码 `system()` 等目标地址 | 需配合其他防线，防不住内存泄露暴露基址 |

## 避坑与边界

- **不要混淆两种「栈溢出」**：平时无限递归触发的 **Stack Overflow** 是整块栈撞上 **Guard Page**，由硬件 MMU 报 Page Fault 拦截；黑客利用的 **Stack Buffer Overflow** 仅在同一合法可写栈页内越界几十字节，MMU 完全不会报警。
- **开启 NX 不等于高枕无忧**：栈页不可执行后，攻击者虽不能直接跑栈里的代码，但仍可借 `ra` 跳去执行 `libc` 里原本就合法可执行的 `system()`（`ret2libc`）。
- **单层机制无法闭环**：MMU 粒度太粗管不到页内、NX 管不到合法库函数复用、ASLR 依赖地址保密，必须由 **Stack Canary + NX + ASLR** 协同堵死攻击链。

## 10 秒自测

1. 同样是往栈里写超了，为什么无限递归会被立刻杀掉，而越界几十字节覆盖 `ra` 却能骗过硬件和 OS？
<details><summary>点击核对要点</summary>MMU 的权限检查最小单位是 Page（通常 4 KB）。无限递归会用尽整块栈并撞到不可读写的 Guard Page，触发 Page Fault；而局部溢出时 <code>buf</code> 与 <code>ra</code> 在同一合法可写栈页内，MMU 认为这是合法的写栈操作。</details>

2. 既然 `libc` 是系统自带的合法共享库，CPU 跳过去执行 `system()` 为什么会导致严重沦陷？
<details><summary>点击核对要点</summary><code>system()</code> 的功能是直接启动 OS 命令行 Shell（<code>/bin/sh</code>）执行任意命令；只要攻击者在覆盖 <code>ra</code> 时顺手把参数（如 RISC-V 的 <code>a0</code>）指向 <code>"/bin/sh"</code>，就能直接拿到交互式命令行控制权。</details>
