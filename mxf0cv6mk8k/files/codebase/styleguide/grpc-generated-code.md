# Javascript and Typescript files (gRPC)

We use gRPC as the communication protocol between some services (i.e. between the Kotlin
backend and [Node email server](https://github.com/Faire/web-email-server)).
To synchronize API types between these services, every backend commit triggers a
[web-api](https://github.com/Faire/web/tree/master/web-api) build (and npm
publication at most once per hour)
where we run the command
[generateGRPCFiles](https://github.com/Faire/web-api/blob/master/scripts/generateGRPCFiles.sh)
to convert proto definitions to corresponding Javascript and Typescript files. These
JS/TS files define the request/response/data types, so that the Node server side can
communicate with Kotlin backend confidently.

To adapt to our existing styles in
[web-api](https://github.com/Faire/web/tree/master/web-api), the generated JS/TS
files follow these rules:

- All fields (except enum fields) are converted to snake cases no matter what original
  case they were
- Enum fields are converted to upper cases no matter what original case they were
- `map` type from the proto file was converted to `Array<Array<Object>>` instead of
  just `Object`. This doesn't work well
  with `web-api`, so we modified
  [jspb.Map](https://github.com/Faire/protobuf/pull/4/files?diff=split&w=1#diff-b632fba88bae31db759dc6fa33638bf44785a7b59b00abc682f1d4b860717833)
  to just emit object with correct serialization & deserialization logic.
- `web-api` uses enum key instead of index, so we modified
  [protobuf](https://github.com/Faire/protobuf) and
  [grpc_tools_node_protoc_ts](https://github.com/Faire/grpc_tools_node_protoc_ts)
  to adapt. For example:

  ```javascript
  // example.proto
  enum Country {
    COUNTRY_UNKNOWN = 0;
    USA = 1;
    CANADA = 2;
  }

  // example_pb.d.ts
  export namespace GeoConstraint {
      export enum Country {
        COUNTRY_UNKNOWN = 0;
        USA = 1;
        CANADA = 2;
      }
      export type AsObject = {
          // Basically we are passing string values "USA", "CANADA" here instead of 1, 2
          country: keyof typeof GeoConstraint.Country | undefined,
      }
  }

  // example_pb.js
  proto.indigofair.Country = {
    COUNTRY_UNKNOWN: 0,
    USA: 1,
    CANADA: 2
  };

  proto.indigofair.GeoConstraint.fromObject = function(obj) {
    var msg = new proto.indigofair.GeoConstraint();
    obj.country != null && jspb.Message.setField(msg, 1,
      typeof obj.country === "string" ? proto.indigofair.Country[obj.country] : obj.country);
    return msg;
  };

  proto.indigofair.geo.GeoConstraint.toObject = function(includeInstance, msg) {
    var f, obj = {
      country: (f = Object.keys(proto.indigofair.Country).find((key) =>
        proto.indigofair.Country[key] === jspb.Message.getField(msg, 1))) == null ?
        undefined : f,
    };

    if (includeInstance) {
      obj.$jspbMessageInstance = msg;
    }
    return obj;
  };
  ```

- `web-api` requires a field to be required but undefinable (i.e it has to be
  explicitly set), so we modified
  [protobuf](https://github.com/Faire/protobuf) and
  [grpc_tools_node_protoc_ts](https://github.com/Faire/grpc_tools_node_protoc_ts) to
  adapt. For example,

  ```ts
  export namespace GeoConstraint {
    export type AsObject = {
      country: keyof typeof proto.indigofair.Country | undefined;
      // instead of country?: keyof typeof proto.indigofair.Country
    };
  }
  ```
