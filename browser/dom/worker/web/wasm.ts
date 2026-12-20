import { Response } from './network'

// QuickJS loads the embedded WebAssembly implementation on first access.
type Bytes = ArrayBuffer | ArrayBufferView
interface WasmApi {
  Module: new (input: Bytes) => object
  Instance: new (module: object, imports?: object) => object
  validate(input: Bytes): boolean
  compile(input: Bytes): Promise<object>
  instantiate(input: object, imports?: object): Promise<object>
  compileStreaming(source: Response | Promise<Response>): Promise<object>
  instantiateStreaming(source: Response | Promise<Response>, imports?: object): Promise<object>
}
const loadWasm: () => WasmApi = Reflect.get(globalThis, 'loadWasm')
Reflect.deleteProperty(globalThis, 'loadWasm')

function installWasm(value: unknown) {
  Object.defineProperty(globalThis, 'WebAssembly', { configurable: true, writable: true, value })
}

let allowCompilation = true
Object.defineProperty(globalThis, 'restrictWasmCompilation', {
  value() { allowCompilation = false },
})

function wasmApi(api: WasmApi) {
  // Respect the offset and length even when a view shares a larger buffer.
  const bytes = (input: Bytes) => ArrayBuffer.isView(input)
    ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
    : input
  const { validate } = api
  api.validate = input => validate(bytes(input))
  api.Module = class Module extends api.Module {
    constructor(input: Bytes) {
      if (!allowCompilation) throw new EvalError('WebAssembly compilation blocked by Content Security Policy')
      super(bytes(input))
    }
  }
  const { Module, Instance } = api
  api.compile = async input => new Module(input)
  api.instantiate = async (input, imports) => {
    if (input instanceof Module) return new Instance(input, imports)
    const module = new Module(input as Bytes)
    return { module, instance: new Instance(module, imports) }
  }
  // The resource transport buffers responses. Enforce the streaming API's MIME check
  // before handing a complete buffer to the engine.
  async function wasmBytes(source: Response | Promise<Response>) {
    const response = await source
    if (!(response instanceof Response) || response.payload.type !== 'application/wasm') {
      throw TypeError('Expected an application/wasm response')
    }
    return response.arrayBuffer()
  }
  api.compileStreaming = async source => api.compile(await wasmBytes(source))
  api.instantiateStreaming = async (source, imports) => api.instantiate(await wasmBytes(source), imports)
  return api
}

Object.defineProperty(globalThis, 'WebAssembly', {
  configurable: true,
  get() {
    const api = wasmApi(loadWasm())
    installWasm(api)
    return api
  },
  set: installWasm,
})
