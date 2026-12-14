package main

import (
	"encoding/binary"
	"io"
	"net"
	"os"
	"os/exec"
	"sync"
)

// Tiny root-shell bridge for AOSP userdebug emulators in CI.
// Stock /system/xbin/su rejects non-shell app UIDs, whereas `adb root` runs in u:r:su:s0.
// The server runs under `adb root` on 127.0.0.1 and multiplexes stdin/stdout/stderr/exit
// for the client binary bind-mounted at /system/xbin/su while SELinux stays Enforcing.

const (
	defaultAddr = "127.0.0.1:42891"

	streamStdin  byte = 0
	streamStdout byte = 1
	streamStderr byte = 2
	streamExit   byte = 3
)

func main() {
	if len(os.Args) >= 2 && os.Args[1] == "--e2e-server" {
		addr := defaultAddr
		if len(os.Args) >= 3 {
			addr = os.Args[2]
		}
		runServer(addr)
		return
	}
	os.Exit(runClient(defaultAddr))
}

type frameWriter struct {
	mu sync.Mutex
	w  io.Writer
}

func (fw *frameWriter) writeFrame(stream byte, data []byte) error {
	fw.mu.Lock()
	defer fw.mu.Unlock()
	var hdr [5]byte
	hdr[0] = stream
	binary.BigEndian.PutUint32(hdr[1:], uint32(len(data)))
	if _, err := fw.w.Write(hdr[:]); err != nil {
		return err
	}
	if len(data) > 0 {
		if _, err := fw.w.Write(data); err != nil {
			return err
		}
	}
	return nil
}

func readFrame(r io.Reader) (byte, []byte, error) {
	var hdr [5]byte
	if _, err := io.ReadFull(r, hdr[:]); err != nil {
		return 0, nil, err
	}
	n := binary.BigEndian.Uint32(hdr[1:])
	buf := make([]byte, n)
	if n > 0 {
		if _, err := io.ReadFull(r, buf); err != nil {
			return 0, nil, err
		}
	}
	return hdr[0], buf, nil
}

func runServer(addr string) {
	ln, err := net.Listen("tcp", addr)
	if err != nil {
		os.Exit(1)
	}
	for {
		conn, err := ln.Accept()
		if err != nil {
			continue
		}
		go handleConn(conn)
	}
}

func handleConn(conn net.Conn) {
	defer conn.Close()

	cmd := exec.Command("/system/bin/sh")
	stdin, err := cmd.StdinPipe()
	if err != nil {
		return
	}
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return
	}
	stderr, err := cmd.StderrPipe()
	if err != nil {
		return
	}
	if err := cmd.Start(); err != nil {
		return
	}

	fw := &frameWriter{w: conn}
	var outWg sync.WaitGroup
	outWg.Add(2)

	pipeOut := func(stream byte, r io.Reader) {
		defer outWg.Done()
		buf := make([]byte, 32*1024)
		for {
			n, err := r.Read(buf)
			if n > 0 {
				if fw.writeFrame(stream, buf[:n]) != nil {
					return
				}
			}
			if err != nil {
				return
			}
		}
	}
	go pipeOut(streamStdout, stdout)
	go pipeOut(streamStderr, stderr)

	go func() {
		defer stdin.Close()
		for {
			stream, data, err := readFrame(conn)
			if err != nil {
				return
			}
			if stream == streamStdin {
				if len(data) == 0 {
					return
				}
				if _, err := stdin.Write(data); err != nil {
					return
				}
			}
		}
	}()

	outWg.Wait()
	exitCode := byte(0)
	if err := cmd.Wait(); err != nil {
		if ee, ok := err.(*exec.ExitError); ok {
			exitCode = byte(ee.ExitCode())
		} else {
			exitCode = 1
		}
	}
	_ = fw.writeFrame(streamExit, []byte{exitCode})
}

func runClient(addr string) int {
	conn, err := net.Dial("tcp", addr)
	if err != nil {
		return 1
	}
	defer conn.Close()

	fw := &frameWriter{w: conn}
	go func() {
		buf := make([]byte, 32*1024)
		for {
			n, err := os.Stdin.Read(buf)
			if n > 0 {
				if fw.writeFrame(streamStdin, buf[:n]) != nil {
					return
				}
			}
			if err != nil {
				_ = fw.writeFrame(streamStdin, nil)
				return
			}
		}
	}()

	for {
		stream, data, err := readFrame(conn)
		if err != nil {
			return 1
		}
		switch stream {
		case streamStdout:
			_, _ = os.Stdout.Write(data)
		case streamStderr:
			_, _ = os.Stderr.Write(data)
		case streamExit:
			if len(data) == 1 {
				return int(data[0])
			}
			return 1
		}
	}
}
