# LSPlant Bridge（初版）

独立的 Android Library 模块 `:bridge`，自有包名
`io.github.atomosink.lsplant.bridge`。采用 Xposed 风格的方法回调，**不是完整 Xposed 实现**。
底层依赖本仓库的 `:lsplant`，native Hook 后端使用已有版本的 Dobby，ART 符号解析使用复制自测试模块的 xDL（许可证保留在 `src/main/jni/xdl/LICENSE`）。

## 使用

在同一 Gradle 工程的应用模块添加：

```kotlin
dependencies {
    implementation(project(":bridge"))
}
```

```java
import io.github.atomosink.lsplant.bridge.HookBridge;
import io.github.atomosink.lsplant.bridge.MethodHook;
import io.github.atomosink.lsplant.bridge.MethodHookParam;
import io.github.atomosink.lsplant.bridge.Unhook;

Unhook handle = HookBridge.findAndHookMethod(
    Example.class, "greet", String.class,
    new MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            param.args[0] = "changed";
        }

        @Override
        protected void afterHookedMethod(MethodHookParam param) {
            param.setResult("result: " + param.getResult());
        }
    });

handle.unhook();
```

`findAndHookMethod` 在指定类中进行精确查找，不查找父类；参数类型仅支持 `Class<?>`，不支持字符串类型名。
构造器通过反射取得 `Constructor` 后传给 `hookMethod`。
首次 native 操作自动初始化，也可以在应用启动早期调用 `HookBridge.initialize()`。
初始化失败会抛出异常；失败后不要尝试反复初始化。不要同时使用本模块和其他初始化同一 LSPlant 实例的封装。

## 回调契约

- `MethodHook(int priority)`：优先级越大，before 越早、after 越晚；同优先级按注册顺序。
- 同一方法支持多个注册；相同回调对象重复注册也属于不同注册，各有自己的 `Unhook`。
- before 中 `setResult` 或 `setThrowable` 会跳过原方法和后续 before。
- after 只执行本次已经进入过 before 的回调，顺序相反。
- 普通回调抛异常：输出错误并恢复此前的结果、异常和提前返回状态；**不回滚参数修改**。
- `MethodReplacement` 抛出的异常作为目标方法的异常传播，而不是被当作普通回调错误忽略。
- 每次调用有独立 `MethodHookParam`；参数数组可以替换，但长度和类型必须符合目标方法。
- `thisObject` 不可替换。构造器中的 receiver 是已有实例，不是新分配的对象。
- 对象返回值检查类型；基本类型由 LSPlant 生成的 DEX 检查和拆箱，必须返回对应包装类型，不能返回 null。
- 回调在调用目标方法的线程执行。递归、重入和跨线程同步由调用者自行约束。

## 原方法与反优化

```java
Object originalResult = HookBridge.invokeOriginalMethod(target, receiver, args);
boolean succeeded = HookBridge.deoptimizeMethod(caller);
```

`invokeOriginalMethod` 跳过本封装回调，原始异常直接抛出，不额外包装 `InvocationTargetException`。
对于已 Hook 的构造器，receiver 必须是已有实例；未 Hook 的构造器不支持此接口。
不存在本封装记录的普通方法使用反射调用，因此不承诺跳过其他框架的 Hook。

内联问题要对 **caller（调用者）** 反优化，不是只处理被 Hook 的 callee。
`deoptimizeMethod` 返回 false 时表示 LSPlant 未完成该操作，不应当作成功。

## 可选 hidden API 访问豁免

默认不开启，普通方法 Hook 不需要它。需要反射访问被限制的 Android 系统内部成员时，
在启动早期、查找成员之前显式调用：

```java
if (!HookBridge.disableHiddenApiRestrictions()) {
    throw new IllegalStateException("当前运行时不支持 hidden API 豁免接口");
}
// 此后再查找要 Hook 的隐藏系统方法。
```

- API 28 以下无需豁免，返回 true；API 28 及以上通过 JNI 调用
  `VMRuntime.setHiddenApiExemptions(new String[]{"L"})`。
- JNI_OnLoad 只准备对象、方法 ID 和参数，不改变豁免列表；接口缺失不影响普通 Hook 初始化。
- false 表示可选私有接口不可用；调用异常直接传播，不能视为成功。
- true 仅表示设置调用完成，不保证所有隐藏接口都可访问。该接口属于非公开 API，ROM 兼容性未验证。
- 作用于当前进程，不赋予 root、跨进程权限，也不绕过系统服务权限检查。
- setter 可能替换其他组件设置的豁免列表；本模块不保存旧策略、不提供恢复，也不缓存成功状态。
- 本模块串行化自身的设置调用，但无法防止其他组件修改策略，或其他线程同时访问受限成员。
  应在启动早期调用，不要在高并发运行中反复切换。
- 不直接复制 AliuHook 的 native 符号调用实现，不引入新的依赖；没有解禁成功的设备实测结论。

## 逻辑取消，不恢复 native 入口

`Unhook.unhook()` / `close()` 幂等移除一个注册。
已经取得回调快照的调用可以继续执行，包括被移除回调的 after。
最后一个回调移除后，桥接直接调用 backup；`isHooked` 返回 false，但 native 跳板仍然存在。
再次注册复用既有桥接。

这是有意的生命周期策略：LSPlant 声明底层 `UnHook` 后调用 backup 是未定义行为，
仅在 Java 回调层计数无法证明没有尚未进入回调的在途调用。
因此本模块不提供 native 恢复或卸载 API，记录和备份会保留至进程结束，
**仍有桥接/反射开销并可能阻止相关类加载器释放**。不要对无限增长的动态方法集合使用它。

安装中的其他线程等待 backup 发布；安装线程自身重入目标方法时明确抛出异常，避免等待自己。
不支持 Hook 封装内部方法；也不要 Hook 本模块安装和调度所依赖的核心反射、类加载、锁、集合等运行时路径。
不要让安装期间的类初始化等待正在调用目标方法的其他线程，可能形成等待环。

## 兼容边界

- 模块最低 API 21，当前 bundled Dobby 后端仅配置 ARM32、ARM64、x86、x86_64，**不配置 riscv64**。
- 不能从 LSPlant README 的支持范围推断整个封装已在相同范围验证。
- 普通/构造器/native 方法的具体可用性仍取决于底层和目标运行时。
- 不包含资源 Hook、模块加载、跨进程注入、实例分配；hidden API 豁免仅通过显式接口开启。
- consumer rules 保留 JNI 与生成 DEX 调用所需的名称；混淆后的实际运行仍需设备验证。
- native 初始化在 JNI_OnLoad 中完成；内存页大小从系统读取，不写死 4 KiB。

## 验证状态

**未在本机构建 LSPlant 本体，未运行 Gradle，未构建 Android AAR/JNI，未执行设备测试。**
仅独立编译 Java 源码并运行调度测试；这不能验证 ART 跳板、JNI 初始化、prefab 打包、构造器 Hook 或 Android 兼容性。

独立 JVM 测试（不调用 Gradle、不加载 JNI）：

```bash
bash bridge/run-jvm-tests.sh
```

测试覆盖优先级、提前返回、参数/结果修改、原始异常、替换异常、反射原方法、
返回类型、重复注册、快照取消、递归、并发、backup 等待与失败、普通回调异常恢复。

设备测试源码在 `src/androidTest/`，包含基本类型、实例方法、构造器与逻辑取消。
必须在有正确 NDK/CMake 和 Android 设备的环境中另行构建、运行。
当前仓库要求的 NDK 与本机已安装版本不同；本次没有修改核心构建版本来绕过它。
