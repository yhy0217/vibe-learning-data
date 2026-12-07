---
id: nmxb1muydpe3j
title: 页表分区与 Page Fault 全链路
summary: 解析页表内核/用户分区隔离机制，以及缺页异常触发时 CPU 流水线、CSR 与 OS 的完整协同链路。
tags: [ECE 320, Virtual Memory, Page Fault, RISC-V CSR]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mxb1jk3e6r56
sourceThread: mx57abouuvo6
createdAt: "2026-12-05T23:28:21.301Z"
updatedAt: "2026-12-05T23:28:21.301Z"
---

## 核心定位

通过将进程页表划分为**用户下半区**与**内核上半区**，结合硬件特权级检查与 **Demand Paging（按需分页）**，同时解决「多进程内存隔离」「内核免切页表直接管理物理内存」以及「物理 DRAM 按需分配」三大系统问题。

## 结构骨架

### 1. 页表分区与权限隔离（Page Table Split）
- **独立根页表**：每个进程在 DRAM 中各有自己的页表，硬件通过 **`satp`** 指向当前进程的根页表。
- **用户下半区（User Space）**：各进程独立，PTE 标记 `U = 1`（User bit）；不做全量预映射，未映射页的 `Valid = 0`，首次访问触发 Page Fault。
- **内核上半区（Kernel Space）**：所有进程的高半区共享同一份内核页表映射，PTE 标记 `U = 0`。MMU 实时比对 CPU 当前 **Privilege Mode（特权级）**：U-mode 访问直接拦截，仅 S-mode 放行。其中 **Direct Map（直接映射区）** 提前映射了整块物理 DRAM。

### 2. Page Fault 硬件-软件协同链路
1. **异常触发与流水线冲刷**：用户访问下半区查到 `Valid = 0` -> 硬件触发 **Trap / Exception（异常陷入）**，自动 **Flush（清空）** 流水线中后续已取指的指令。
2. **保存现场与切态**：硬件将案发现场自动写入 CSR，特权级切至 S-mode，`PC` 跳转至 `stvec` 指向的 OS **Trap Handler（异常处理程序）**。
3. **OS 分配并补写 PTE**：OS 读 `stval` 获知出错的 `User_VA` -> 挑选一块**空闲物理页帧（Free Physical Page Frame）** -> 通过上半区 Direct Map 将该物理页清零 -> 将 `User_VA -> 新物理页` 写入用户下半区的 PTE。
4. **恢复现场并重跑**：OS 执行 **`sret`**（x86 为 `iret`），恢复用户态并将 `PC` 置回 `sepc`，**重新执行刚才出错的那条原指令**。

### 3. RISC-V CSR 精确分工

| CSR / 指令 | 角色 | Page Fault 中的动作 |
| :--- | :--- | :--- |
| **`satp`** | 根页表地址 | MMU 靠它定位当前进程在 DRAM 中的根页表 |
| **`stval`** | 出错虚拟地址 | 硬件自动填入触发缺页的 `User_VA`（x86 为 `CR2`） |
| **`scause`** | 异常原因 | 标记取指 / 读 / 写缺页，供 OS 区分异常类型 |
| **`sepc`** | 出错指令 PC | 保存失败的用户指令地址，供修复后回来重跑 |
| **`stvec`** | 异常处理入口 | 硬件强制 `PC = stvec`，跳入 OS Trap Handler |
| **`sstatus`** | 特权级与状态 | 记录异常前特权级（`SPP = 0`）并切入 S-mode |
| **`sret`** | 特权返回指令 | 恢复 `PC = sepc` 并切回 U-mode，原指令重跑成功 |

## 我的原始理解与修正

> **原始 Prompt 记录**：
> 我应该怎么理解页表分内核专用区和用户进程专用区啊，所以是内核专用区是只有在相关 CSR（privilege mode）设置为内核态的时候才能访问，然后相当于每个进程在主存 dram 里面都有自己的用户专用页表是吗？
> 然后 os 对应的页表已经提前映射好了所有物理内存，即可以确保访问任何虚拟地址对应的物理内存的映射都已经在页表中；但是用户进程并没有这个预处理，且他们只被允许访问对应的那个下半区，然后这个下半区如果没有虚拟地址映射到物理内存的记录（PTE？），就会触发 page fault（trap / exception，设置 csr，拉高 stall，触发 flush）然后切换到内核态（PC 指向 os 程序 trap handler）让 os 找一个当前为空的虚拟地址然后映射到对应的物理地址然后给当前地址清零，清零后操作内存记录 PTE 到用户对应的下半区，然后恢复 csr 和流水线执行使得 pc 回到用户程序对应的 instructions？

- **完全正确（95%）**：特权级拦截（`U = 0`）、每进程 DRAM 独立用户页表、Page Fault 触发 Trap/CSR/Flush/切态、以及修完 PTE 后恢复 CSR 与 `PC` 重跑原指令，整条软硬件链路全部打通。
- **核心修正（方向拧正）**：不是「让 OS 找一个当前为空的**虚拟地址**映射到对应的物理地址」，而是**出错的 `User_VA` 已经已知**（硬件记在 `stval`），OS 要找的是「当前为空的**物理页帧（Free Physical Page Frame）**」，通过上半区 Direct Map 清零后，将 `已知 User_VA -> 新空闲物理页` 写入用户下半区 PTE。
- **边界补充**：内核区并非「随便乱写一个内核虚拟地址都能访问」，只有合法的 **Direct Map** 覆盖所有物理内存且永不缺页。

## 关键权衡（Tradeoffs）

| 设计维度 | 当前方案 | 收益 | 代价 / 约束 |
| :--- | :--- | :--- | :--- |
| **内核上半区映射** | 所有进程共享内核页表 + Direct Map | 陷入内核无需切换页表；OS 可直接清零任意物理页 | 强依赖 PTE `U` 位与硬件特权级隔离 |
| **用户下半区映射** | Demand Paging（按需分配，未预映射） | 节省物理 DRAM，加快进程启动 | 首次访问触发 Page Fault（Flush + 陷入 OS 开销） |

## 避坑与边界

- **映射方向切勿写反**：缺页时 `User_VA` 是已知条件（存在 `stval` / `CR2`），OS 分配的是**空闲物理页（Free Physical Page Frame）**，再建立 `User_VA -> Free PA` 的 PTE。
- **返回执行的是「原指令」**：`sret` 恢复 `PC = sepc`，重跑的是**刚才失败的那一条指令**（不是下一条 `sepc + 4`），因为原指令尚未完成访存。
- **内核态也会缺页崩溃**：Direct Map 保证合法物理内存访问永不缺页，但若内核代码出现野指针访问非法内核 VA，仍会触发内核态 Page Fault，直接导致 **Kernel Panic（内核崩溃）**。

## 10 秒自测

1. Page Fault 陷入 OS 后，OS 从哪里知道出错的 `User_VA`？它接下来要找的空闲资源是什么？
2. 为什么用户态即使知道内核上半区的虚拟地址也无法读写？OS 修完 PTE 执行 `sret` 后，`PC` 指向哪一条指令？

<details><summary>点击核对要点</summary>

1. 硬件触发异常时已自动把出错的 `User_VA` 写入 **`stval`**（x86 为 `CR2`）；OS 接下来要找的是**空闲物理页帧（Free Physical Page Frame）**，通过 Direct Map 清零后填入用户下半区 PTE。
2. 内核上半区 PTE 的 **`U = 0`**，MMU 实时检查 Privilege Mode，U-mode 访问会被硬件直接拦截；`sret` 会把 `PC` 恢复为 **`sepc`**，即**刚才触发缺页的那条原指令**，让它重新执行一遍。

</details>
